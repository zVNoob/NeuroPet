package com.group_finity.mascot.neuro;

import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.ptr.PointerByReference;

import java.io.File;
import java.io.IOException;
import java.util.Collections;

/** Decodes local audio to packed, native-endian stereo PCM using system FFmpeg libraries. */
final class LinuxSongDecoder {
    static final int RATE = 44100;
    static final int FRAME_BYTES = 4;
    private static final int EOF = -541478725; // AVERROR_EOF
    private static final int SEARCH_CHILDREN = 1; // AV_OPT_SEARCH_CHILDREN
    private static LinuxSongDecoder active;

    private final Filter filter;
    private final Util util;
    private final Pointer movie, format, sink;

    private LinuxSongDecoder(int filterMajor, int utilMajor) throws IOException {
        filter = load("libavfilter.so." + filterMajor, Filter.class);
        util = load("libavutil.so." + utilMajor, Util.class);
        if ((filter.avfilter_version() >>> 16) != filterMajor || (util.avutil_version() >>> 16) != utilMajor)
            throw new IOException("Unexpected FFmpeg library version");
        movie = filter.avfilter_get_by_name("amovie");
        format = filter.avfilter_get_by_name("aformat");
        sink = filter.avfilter_get_by_name("abuffersink");
        if (movie == null || format == null || sink == null)
            throw new IOException("FFmpeg audio decoding filters are unavailable");
    }

    static synchronized LinuxSongDecoder require() throws IOException {
        if (active != null) return active;
        IOException unavailable = new IOException("FFmpeg 5–8 shared libraries with audio decoding are required");
        // AVFrame's public prefix is verified for these matching libavfilter/libavutil ABIs.
        for (int major = 11; major >= 8; major--) {
            try {
                active = new LinuxSongDecoder(major, major + 49);
                return active;
            } catch (RuntimeException | LinkageError | IOException e) {
                unavailable.addSuppressed(e);
            }
        }
        throw unavailable;
    }

    private static <T extends Library> T load(String library, Class<T> type) {
        return Native.load(library, type, Collections.singletonMap(Library.OPTION_STRING_ENCODING, "UTF-8"));
    }

    interface Pcm {
        void write(byte[] bytes, int length) throws IOException;
    }

    void decode(File file, Pcm output) throws IOException {
        if (!file.isFile()) throw new IOException("Song file not found: " + file);
        Pointer graph = filter.avfilter_graph_alloc();
        if (graph == null) throw new IOException("Could not allocate the FFmpeg audio graph");
        Pointer frame = null;
        try {
            check(util.av_opt_set(graph, "threads", "1", 0), "could not set audio filter threads");
            Pointer source = filter.avfilter_graph_alloc_filter(graph, movie, "song");
            if (source == null) throw new IOException("Could not allocate the FFmpeg audio source");
            // Set the filename as an option to avoid treating filename punctuation as filter syntax.
            check(util.av_opt_set(source, "filename", file.getAbsolutePath(), SEARCH_CHILDREN), "could not set song path");
            check(util.av_opt_set(source, "format_opts", "protocol_whitelist=file", SEARCH_CHILDREN),
                    "could not restrict FFmpeg to local files");
            check(util.av_opt_set(source, "dec_threads", "1", SEARCH_CHILDREN), "could not set audio decoder threads");
            check(filter.avfilter_init_str(source, null), "could not open song");

            Pointer pcm = add(graph, format, "pcm", "sample_fmts=s16:sample_rates=" + RATE + ":channel_layouts=stereo");
            Pointer outputSink = add(graph, sink, "output", null);
            check(filter.avfilter_link(source, 0, pcm, 0), "could not connect the audio decoder");
            check(filter.avfilter_link(pcm, 0, outputSink, 0), "could not connect the audio output");
            check(filter.avfilter_graph_config(graph, null), "could not configure stereo PCM");
            frame = util.av_frame_alloc();
            if (frame == null) throw new IOException("Could not allocate an FFmpeg audio frame");

            AudioFrame samples = new AudioFrame(frame);
            byte[] bytes = new byte[8192];
            for (;;) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("Song decoding interrupted");
                int result = filter.av_buffersink_get_frame(outputSink, frame);
                if (result == EOF) return;
                check(result, "could not decode song audio");
                try {
                    samples.read();
                    if (samples.count < 0 || samples.count > samples.lineSize[0] / FRAME_BYTES
                            || samples.count > 0 && samples.data[0] == null)
                        throw new IOException("FFmpeg returned an invalid PCM frame");
                    int length = samples.count * FRAME_BYTES;
                    if (length == 0) continue;
                    if (bytes.length < length) bytes = new byte[length];
                    samples.data[0].read(0, bytes, 0, length);
                    output.write(bytes, length);
                } finally {
                    util.av_frame_unref(frame);
                }
            }
        } finally {
            if (frame != null) util.av_frame_free(new PointerByReference(frame));
            filter.avfilter_graph_free(new PointerByReference(graph));
        }
    }

    private Pointer add(Pointer graph, Pointer definition, String name, String options) throws IOException {
        PointerByReference context = new PointerByReference();
        check(filter.avfilter_graph_create_filter(context, definition, name, options, null, graph),
                "could not create " + name + " filter");
        return context.getValue();
    }

    private void check(int result, String operation) throws IOException {
        if (result >= 0) return;
        try (Memory error = new Memory(256)) {
            util.av_strerror(result, error, new com.sun.jna.NativeLong(error.size()));
            throw new IOException(operation + ": " + error.getString(0, "UTF-8"));
        }
    }

    @Structure.FieldOrder({"data", "lineSize", "extendedData", "width", "height", "count"})
    public static final class AudioFrame extends Structure {
        public Pointer[] data = new Pointer[8];
        public int[] lineSize = new int[8];
        public Pointer extendedData;
        public int width, height, count;

        AudioFrame(Pointer frame) { super(frame); }
    }

    public interface Filter extends Library {
        int avfilter_version();
        Pointer avfilter_get_by_name(String name);
        Pointer avfilter_graph_alloc();
        void avfilter_graph_free(PointerByReference graph);
        Pointer avfilter_graph_alloc_filter(Pointer graph, Pointer definition, String name);
        int avfilter_init_str(Pointer context, String options);
        int avfilter_graph_create_filter(PointerByReference context, Pointer definition, String name, String options,
                                         Pointer opaque, Pointer graph);
        int avfilter_link(Pointer source, int sourcePad, Pointer sink, int sinkPad);
        int avfilter_graph_config(Pointer graph, Pointer logContext);
        int av_buffersink_get_frame(Pointer sink, Pointer frame);
    }

    public interface Util extends Library {
        int avutil_version();
        int av_opt_set(Pointer object, String name, String value, int flags);
        int av_strerror(int code, Pointer text, com.sun.jna.NativeLong length);
        Pointer av_frame_alloc();
        void av_frame_unref(Pointer frame);
        void av_frame_free(PointerByReference frame);
    }
}
