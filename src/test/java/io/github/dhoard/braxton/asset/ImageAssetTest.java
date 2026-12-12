/*
 * Copyright (c) 2026-present Douglas Hoard
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package io.github.dhoard.braxton.asset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Decoding happens once, pixels are copied, and failures are diagnostics.
 */
class ImageAssetTest {

    @Test
    void anImageIsCopiedIntoAnImmutableSnapshot() {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 0xFFFF0000);
        image.setRGB(1, 1, 0x8000FF00);
        ImageAsset asset = ImageAsset.of(image);
        image.setRGB(0, 0, 0xFF0000FF);
        assertThat(asset.width()).isEqualTo(2);
        assertThat(asset.height()).isEqualTo(2);
        assertThat(asset.argb(0, 0))
                .as("mutating the source must not change the asset")
                .isEqualTo(0xFFFF0000);
        assertThat(asset.argb(1, 1)).isEqualTo(0x8000FF00);
        assertThat(asset.argb(-1, 0)).isZero();
        assertThat(asset.argb(2, 0)).isZero();
        int[] pixels = asset.pixels();
        pixels[0] = 0;
        assertThat(asset.argb(0, 0)).as("pixels() is a copy").isEqualTo(0xFFFF0000);
        assertThatThrownBy(() -> ImageAsset.of(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aLoadedAssetDoesNotRereadAReplacedOrDeletedFile(@TempDir Path directory) throws IOException {
        Path path = directory.resolve("snapshot.png");
        BufferedImage source = new BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB);
        source.setRGB(0, 0, 0x80FF0000);
        source.setRGB(1, 0, 0xFF0000FF);
        assertThat(ImageIO.write(source, "png", path.toFile())).isTrue();
        ImageAsset snapshot = ImageAsset.load(path);
        assertThat(snapshot.pixels()).containsExactly(0x80FF0000, 0xFF0000FF);

        BufferedImage replacement = new BufferedImage(1, 2, BufferedImage.TYPE_INT_ARGB);
        replacement.setRGB(0, 0, 0xFF00FF00);
        assertThat(ImageIO.write(replacement, "png", path.toFile())).isTrue();
        ImageAsset next = ImageAsset.load(path);
        Files.delete(path);
        int[] copy = snapshot.pixels();
        copy[0] = 0;

        assertThat(snapshot.width()).isEqualTo(2);
        assertThat(snapshot.height()).isEqualTo(1);
        assertThat(snapshot.argb(0, 0)).isEqualTo(0x80FF0000);
        assertThat(snapshot.argb(1, 0)).isEqualTo(0xFF0000FF);
        assertThat(next.width()).isEqualTo(1);
        assertThat(next.height()).isEqualTo(2);
        assertThat(next.argb(0, 0)).isEqualTo(0xFF00FF00);
    }

    @Test
    void anImagePastThePixelCeilingIsRejectedBeforeItIsCopied(@TempDir Path directory) throws IOException {
        // One pixel past the documented 4,194,304-pixel ceiling, in a single row so the file itself
        // stays tiny: the dimensions must be refused before any raster is decoded, not after.
        BufferedImage wide = new BufferedImage(4_194_305, 1, BufferedImage.TYPE_INT_ARGB);
        assertThatThrownBy(() -> ImageAsset.of(wide))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("4194304")
                .hasMessageContaining("4194305x1");

        Path png = directory.resolve("wide.png");
        assertThat(ImageIO.write(wide, "png", png.toFile())).isTrue();
        assertThatThrownBy(() -> ImageAsset.load(png))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("4194304")
                .hasMessageContaining("4194305x1");
    }

    @Test
    void anImageAtThePixelCeilingStillLoadsAndCopies(@TempDir Path directory) throws IOException {
        BufferedImage widest = new BufferedImage(4_194_304, 1, BufferedImage.TYPE_INT_ARGB);
        widest.setRGB(4_194_303, 0, 0xFF123456);
        ImageAsset atLimit = ImageAsset.of(widest);
        assertThat(atLimit.width()).isEqualTo(4_194_304);
        assertThat(atLimit.argb(4_194_303, 0)).isEqualTo(0xFF123456);

        Path png = directory.resolve("widest.png");
        assertThat(ImageIO.write(widest, "png", png.toFile())).isTrue();
        ImageAsset loaded = ImageAsset.load(png);
        assertThat(loaded.width()).isEqualTo(4_194_304);
        assertThat(loaded.argb(4_194_303, 0)).isEqualTo(0xFF123456);
    }

    @Test
    void loadingRejectsMissingAndUnsupportedFiles(@TempDir Path directory) throws IOException {
        assertThatThrownBy(() -> ImageAsset.load(null)).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> ImageAsset.load(directory.resolve("absent.png")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("not found");
        Path text = directory.resolve("notes.txt");
        Files.writeString(text, "not an image");
        assertThatThrownBy(() -> ImageAsset.load(text))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("unsupported");
        Path png = directory.resolve("pixel.png");
        ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), "png", png.toFile());
        ImageAsset loaded = ImageAsset.load(png);
        assertThat(loaded.width()).isEqualTo(1);
        assertThat(loaded.height()).isEqualTo(1);
    }

    @Test
    void decodingReleasesTheImageIoCacheFile(@TempDir Path directory) throws IOException {
        Path source = directory.resolve("pixel.png");
        ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), "png", source.toFile());
        checkCacheCleanup(directory, () -> ImageAsset.load(source));
    }

    @Test
    void anUnsupportedFormatAlsoReleasesTheImageIoCacheFile(@TempDir Path directory) throws IOException {
        Path source = Files.writeString(directory.resolve("broken.png"), "not an image");
        checkCacheCleanup(
                directory,
                () -> assertThatThrownBy(() -> ImageAsset.load(source)).isInstanceOf(IOException.class));
    }

    private void checkCacheCleanup(Path directory, org.junit.jupiter.api.function.Executable load) throws IOException {
        Path cache = Files.createDirectory(directory.resolve("cache"));
        var previous = ImageIO.getCacheDirectory();
        boolean enabled = ImageIO.getUseCache();
        try {
            ImageIO.setCacheDirectory(cache.toFile());
            ImageIO.setUseCache(true);
            org.junit.jupiter.api.Assertions.assertDoesNotThrow(load);
            assertThat(cache).isEmptyDirectory();
        } finally {
            ImageIO.setUseCache(enabled);
            ImageIO.setCacheDirectory(previous);
        }
    }
}
