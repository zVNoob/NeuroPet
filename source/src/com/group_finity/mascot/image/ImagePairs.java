package com.group_finity.mascot.image;

import com.group_finity.mascot.Main;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.IIOException;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Loads and stores image pairs lazily via {@link ImagePair} {@link java.lang.ref.SoftReference SoftReferences}.
 *
 * @author Yuki Yamada
 * @author Shimeji-ee Group
 */
public final class ImagePairs {
    private static final Logger log = LoggerFactory.getLogger(ImagePairs.class);

    public record ImageKey(int anchorX, int anchorY, String path, String rightPath) {
    }

    private static final Map<ImageKey, ImagePair> imagePairs = new ConcurrentHashMap<>();
    private static final Map<String, List<ImageKey>> IMAGESETS_TO_IMAGEPAIRS = new ConcurrentHashMap<>();

    private ImagePairs() {
        throw new UnsupportedOperationException("ImagePairs is a static class and cannot be instantiated");
    }

    public static ImageKey load(final Path path, final Path rightPath, final int anchorX, final int anchorY,
                                final double scaling, final Filter filter, final double opacity) throws IOException {
        ImageKey key = new ImageKey(anchorX, anchorY,
                path.toString(), rightPath == null ? null : rightPath.toString());

        if (imagePairs.containsKey(key)) {
            return key;
        }

        imagePairs.put(key, createLazyPair(path, rightPath, anchorX, anchorY, scaling, filter, opacity));
        return key;
    }

    private static ImagePair createLazyPair(final Path path, final Path rightPath, final int anchorX, final int anchorY,
                                            final double scaling, final Filter filter, final double opacity) throws IOException {
        Path leftFile = Main.IMAGE_DIRECTORY.resolve(path);
        if (!Files.isReadable(leftFile)) {
            throw new IIOException("Can't read input file: " + leftFile);
        }
        Path rightFile = rightPath == null ? null : Main.IMAGE_DIRECTORY.resolve(rightPath);
        if (rightFile != null && !Files.isReadable(rightFile)) {
            throw new IIOException("Can't read input file: " + rightFile);
        }

        return new ImagePair(lookRight -> {
            Path chosen = lookRight && rightFile != null ? rightFile : leftFile;
            try {
                BufferedImage img;
                try (InputStream input = Files.newInputStream(chosen)) {
                    img = ImageUtils.toCompatibleImage(ImageIO.read(input));
                }
                img = ImageUtils.premultiply(ImageUtils.scale(img, scaling, filter), opacity);
                if (lookRight && rightFile == null) {
                    img = ImageUtils.flip(img);
                }
                int scaledAnchorX = (int) Math.round(anchorX * scaling);
                int scaledAnchorY = (int) Math.round(anchorY * scaling);
                return lookRight
                        ? new MascotImage(img, new Point(img.getWidth() - scaledAnchorX, scaledAnchorY))
                        : new MascotImage(img, new Point(scaledAnchorX, scaledAnchorY));
            } catch (IOException | RuntimeException e) {
                log.warn("Failed to lazily decode mascot image \"{}\"", chosen, e);
                return null;
            }
        });
    }

    public static void reloadAll(final String imageSet, final double scaling, final Filter filter,
                                 final double opacity) throws IOException {
        if (!IMAGESETS_TO_IMAGEPAIRS.containsKey(imageSet)) {
            return;
        }

        List<ImageKey> usedImagePairs = IMAGESETS_TO_IMAGEPAIRS.get(imageSet);
        for (ImageKey key : usedImagePairs) {
            flushPair(imagePairs.get(key));
            reload(key, scaling, filter, opacity);
        }
    }

    public static void reload(final ImageKey key, final double scaling, final Filter filter,
                              final double opacity) throws IOException {
        final Path path = Path.of(key.path());
        final Path rightPath = key.rightPath() == null ? null : Path.of(key.rightPath());
        imagePairs.put(key, createLazyPair(path, rightPath, key.anchorX(), key.anchorY(), scaling, filter, opacity));
    }

    public static boolean contains(ImageKey key) {
        return imagePairs.containsKey(key);
    }

    public static ImagePair get(ImageKey key) {
        return key == null ? null : imagePairs.get(key);
    }

    public static void addUsage(ImageKey imagePair, String imageSet) {
        if (!IMAGESETS_TO_IMAGEPAIRS.containsKey(imageSet)) {
            IMAGESETS_TO_IMAGEPAIRS.put(imageSet, new ArrayList<>());
        }
        if (!IMAGESETS_TO_IMAGEPAIRS.get(imageSet).contains(imagePair)) {
            IMAGESETS_TO_IMAGEPAIRS.get(imageSet).add(imagePair);
        }
    }

    public static void removeAll(String imageSet) {
        if (!IMAGESETS_TO_IMAGEPAIRS.containsKey(imageSet)) {
            return;
        }

        for (ImageKey imagePair : IMAGESETS_TO_IMAGEPAIRS.get(imageSet)) {
            flushPair(imagePairs.remove(imagePair));
        }

        IMAGESETS_TO_IMAGEPAIRS.remove(imageSet);
    }

    public static void clear() {
        if (!imagePairs.isEmpty()) {
            for (ImagePair imagePair : imagePairs.values()) {
                flushPair(imagePair);
            }
            imagePairs.clear();
        }
        IMAGESETS_TO_IMAGEPAIRS.clear();
    }

    private static void flushPair(ImagePair pair) {
        if (pair == null) {
            return;
        }
        MascotImage left = pair.loaded(false);
        if (left != null) {
            left.getImage().flush();
        }
        MascotImage right = pair.loaded(true);
        if (right != null) {
            right.getImage().flush();
        }
    }
}
