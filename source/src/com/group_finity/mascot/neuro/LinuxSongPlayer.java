package com.group_finity.mascot.neuro;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Plays the FFmpeg decode through Java Sound and uses the output clock for animation. */
final class LinuxSongPlayer implements Songs.Player {
    private static final Logger LOG = Logger.getLogger(LinuxSongPlayer.class.getName());
    private static final int RATE = LinuxSongDecoder.RATE;
    private static final int FRAME_BYTES = LinuxSongDecoder.FRAME_BYTES;
    private static final AudioFormat FORMAT = new AudioFormat(RATE, 16, 2, true,
            ByteOrder.nativeOrder() == ByteOrder.BIG_ENDIAN);

    private final Object state = new Object();
    private Path pcm;
    private SourceDataLine line;
    private Thread worker;
    private double duration;
    private volatile double gain = 1;
    private boolean playing;
    private volatile boolean closed, finished, failed;

    @Override public boolean open(File file) {
        try {
            pcm = Files.createTempFile("neuropet-song-", ".pcm");
            pcm.toFile().deleteOnExit();
            try (BufferedOutputStream output = new BufferedOutputStream(Files.newOutputStream(pcm))) {
                LinuxSongDecoder.require().decode(file, (bytes, length) -> output.write(bytes, 0, length));
            }
            long size = Files.size(pcm);
            if (size == 0) return false;
            duration = (double) size / (FRAME_BYTES * RATE);
            line = AudioSystem.getSourceDataLine(FORMAT);
            line.open(FORMAT, RATE * FRAME_BYTES / 20); // about 50ms for volume changes
            return true;
        } catch (IOException | LineUnavailableException | RuntimeException e) {
            LOG.log(Level.WARNING, "Could not open song " + file, e);
            return false;
        }
    }

    @Override public double length() { return duration; }
    @Override public double position() {
        return line == null || failed ? -1 : line.getLongFramePosition() / (double) RATE;
    }
    @Override public boolean ended() { return finished || failed; }
    @Override public void volume(double value) { gain = Math.max(0, Math.min(1, value)); }

    @Override public void play() {
        synchronized (state) {
            if (closed || finished || failed || line == null || playing) return;
            line.start();
            playing = true;
            if (worker == null) {
                worker = new Thread(this::pump, "NeuroSongAudio");
                worker.setDaemon(true);
                worker.start();
            }
            state.notifyAll();
        }
    }

    @Override public void pause() {
        synchronized (state) {
            playing = false;
            if (line != null) line.stop();
        }
    }

    private void pump() {
        try (InputStream input = new BufferedInputStream(Files.newInputStream(pcm))) {
            byte[] bytes = new byte[4096];
            ByteBuffer samples = ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder());
            for (;;) {
                synchronized (state) {
                    while (!playing && !closed) state.wait();
                    if (closed) return;
                }
                int length = read(input, bytes);
                if (length == 0) break;
                double volume = gain;
                if (volume < 1) {
                    for (int i = 0; i < length; i += 2)
                        samples.putShort(i, (short) Math.round(samples.getShort(i) * volume));
                }
                int sent = 0;
                while (sent < length && !closed) {
                    synchronized (state) {
                        while (!playing && !closed) state.wait();
                        if (closed) return;
                    }
                    sent += line.write(bytes, sent, length - sent);
                }
            }
            if (!closed) {
                line.drain();
                finished = true;
            }
        } catch (IOException | RuntimeException e) {
            if (!closed) {
                failed = true;
                LOG.log(Level.WARNING, "Linux song playback failed", e);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (!closed) failed = true;
        }
    }

    private static int read(InputStream input, byte[] bytes) throws IOException {
        int count = 0;
        while (count < bytes.length) {
            int n = input.read(bytes, count, bytes.length - count);
            if (n < 0) break;
            count += n;
        }
        if (count % FRAME_BYTES != 0) throw new IOException("Incomplete stereo PCM frame");
        return count;
    }

    @Override public void close() {
        synchronized (state) {
            closed = true;
            state.notifyAll();
        }
        if (line != null) line.close();
        if (worker != null) worker.interrupt();
        if (pcm != null) {
            try { Files.deleteIfExists(pcm); }
            catch (IOException e) { LOG.log(Level.FINE, "Could not remove decoded song", e); }
        }
    }
}
