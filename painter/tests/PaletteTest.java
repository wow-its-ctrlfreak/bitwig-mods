package me.ctrlfreak.bitwig.painter;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class PaletteTest {
    public static void main(String[] args) throws Exception {
        check(PaletteImport.text("CSS #ace, #Ace7 #abcde #A0B1C2 / #ace #abcdef08 #xyz #fff_z"),
                List.of(0xAACCEE, 0xAACCEE, 0x0ABCDE, 0xA0B1C2, 0xAACCEE));
        check(PaletteImport.hex(0xA0B), "#000A0B");
        List<Integer> million = PaletteImport.text("#123456 ".repeat(PaletteImport.CAPACITY - 1) + "#abcdef");
        check(million.size(), 1_000_000);
        check(PaletteImport.text(PaletteImport.encode(million)), million);
        try {
            PaletteImport.text("#fff ".repeat(PaletteImport.CAPACITY + 1));
            throw new AssertionError("Expected an error for an oversized palette");
        } catch (IllegalArgumentException expected) {
            // An oversized import must not silently truncate the source.
        }

        Path file = Files.createTempFile("painter-palette-test-", ".data");
        try {
            Files.writeString(file, PaletteImport.encode(million));
            check(PaletteImport.file(file), million);
            PaletteImport.writeText(file, List.of(0x001122, 0xABCDEF, 0x001122));
            check(Files.readString(file), "#001122\n#ABCDEF\n#001122\n");
            check(PaletteImport.file(file), List.of(0x001122, 0xABCDEF, 0x001122));
            Files.writeString(file, "Палитра\n#123456\n#abc", StandardCharsets.UTF_16);
            check(PaletteImport.file(file), List.of(0x123456, 0xAABBCC));

            var image = new BufferedImage(200, 200, BufferedImage.TYPE_INT_ARGB);
            var graphics = image.createGraphics();
            graphics.setColor(Color.GRAY);
            graphics.fillRect(0, 0, 190, 185);
            graphics.setColor(Color.RED);
            graphics.fillRect(12, 12, 20, 10);
            graphics.setColor(Color.CYAN);
            graphics.fillRect(45, 70, 18, 12);
            graphics.setColor(Color.YELLOW);
            graphics.fillRect(60, 10, 4, 10);
            graphics.dispose();
            ImageIO.write(image, "png", file.toFile()); // Detect the image even with an unrelated extension.
            List<Integer> colors = PaletteImport.file(file);
            check(colors.size(), 4);
            check(colors.containsAll(List.of(0x808080, 0xFF0000, 0x00FFFF, 0xFFFF00)), true);
            check(PaletteImport.image(new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB)), List.of());

            var swatches = new BufferedImage(9, 3, BufferedImage.TYPE_INT_RGB);
            List<Integer> expected = java.util.stream.IntStream.range(0, 27).map(i -> (i + 1) * 0x080402).boxed().toList();
            for (int i = 0; i < expected.size(); i++) {
                swatches.setRGB(i % 9, i / 9, expected.get(i));
            }
            ImageIO.write(swatches, "png", file.toFile());
            check(PaletteImport.file(file), expected);

            var whiteTints = new BufferedImage(6, 1, BufferedImage.TYPE_INT_RGB);
            List<Integer> tints = List.of(0xF9FAFC, 0xEBFFFE, 0xFFF6FC, 0xEAEFF7, 0xC2FCFE, 0xFFF3C1);
            for (int x = 0; x < tints.size(); x++) {
                whiteTints.setRGB(x, 0, tints.get(x));
            }
            check(PaletteImport.image(whiteTints), List.of(0xF9FAFC, 0xEAEFF7, 0xC2FCFE, 0xFFF3C1));

            var sheet = new BufferedImage(200, 150, BufferedImage.TYPE_INT_RGB);
            var sheetGraphics = sheet.createGraphics();
            sheetGraphics.setColor(new Color(0x151515));
            sheetGraphics.fillRect(0, 0, 200, 150);
            int[] ramp = {0xFFB1AC, 0xD97281, 0x943858, 0xC8FFE5, 0x63D9B3, 0x237B77};
            for (int i = 0; i < ramp.length; i++) {
                sheetGraphics.setColor(new Color(ramp[i]));
                sheetGraphics.fillRect(20 + (i % 3) * 50, 15 + i / 3 * 70, 50, 45);
            }
            sheetGraphics.setColor(new Color(0xFFB1AD));
            sheetGraphics.fillRect(20, 15, 5, 5); // An almost identical variation within the first swatch.
            sheetGraphics.setColor(new Color(0x756253));
            sheetGraphics.fillRect(19, 15, 1, 1); // A fringe pixel is not another swatch.
            sheetGraphics.dispose();
            check(PaletteImport.image(sheet), java.util.Arrays.stream(ramp).boxed().toList());

            var jpeg = new BufferedImage(423, 288, BufferedImage.TYPE_INT_RGB);
            var jpegGraphics = jpeg.createGraphics();
            for (int x = 0; x < 9; x++) {
                for (int y = 0; y < 9; y++) {
                    jpegGraphics.setColor(Color.getHSBColor(x / 9f, 0.25f + y * 0.065f, 0.95f - y * 0.085f));
                    jpegGraphics.fillRect(x * 47, y * 32, 47, 32);
                }
            }
            jpegGraphics.dispose();
            ImageIO.write(jpeg, "jpg", file.toFile());
            check(PaletteImport.file(file).size(), 81);
        } finally {
            Files.deleteIfExists(file);
        }

        var cursor = new PaletteCursor();
        check(cursor.next(5), 0);
        check(cursor.move(5, 1, false, 3), 0);
        check(cursor.move(5, -1, false, 3), 4);
        check(cursor.move(5, 1, true, 3), 2);
        check(cursor.move(5, -1, true, 3), 4);
        check(cursor.move(5, -1, true, 3), 1);
        check(cursor.move(5, -1, true, 3), 0);
        check(cursor.next(5), 0);
        check(cursor.move(5, -1, false, 3), 4);
        check(cursor.move(5, -1, true, 3), 1);
        check(cursor.move(5, 1, false, 3), 2);
        check(cursor.move(5, -1, true, 3), 4);
        check(cursor.move(5, -1, true, 3), 1);
        check(cursor.next(5), 2);
        cursor.reset();
        check(cursor.move(5, 1, true, 3), 2);
        cursor.reset();
        check(cursor.move(1, -1, true, 1000), 0);
        cursor.selectNext(500_000, PaletteImport.CAPACITY);
        check(cursor.next(PaletteImport.CAPACITY), 500_000);
        check(cursor.move(PaletteImport.CAPACITY, 1, false, 5), 500_000);
        System.out.println("PALETTE_TEST_OK");

        if (args.length > 0) {
            checkImage(Path.of(args[0]));
        }
    }

    private static void checkImage(Path path) throws Exception {
        List<Integer> colors = PaletteImport.file(path);
        System.out.println("Image: " + colors.size() + " colours, first sixteen "
                + colors.stream().limit(16).map(PaletteImport::hex).toList());
        if (colors.stream().filter(PaletteTest::isAccent).count() < 5) {
            throw new AssertionError("Expected at least five chromatic accents in the supplied screenshot");
        }
    }

    private static boolean isAccent(int rgb) {
        float[] hsb = Color.RGBtoHSB(rgb >> 16, rgb >> 8 & 255, rgb & 255, null);
        return hsb[1] > 0.4f && hsb[2] > 0.3f;
    }

    private static void check(Object actual, Object expected) {
        if (!expected.equals(actual)) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }
}
