import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Check real captures of the sample player against the dark grey settings page. */
final class CheckCapture {
    private static boolean black(BufferedImage image, int x, int y) {
        int rgb = image.getRGB(x, y);
        return (rgb & 0xf8f8f8) == 0;
    }

    private static int measure(String name) throws Exception {
        BufferedImage image = ImageIO.read(new File("previews/" + name + ".png"));
        if (image == null) throw new AssertionError("No capture for " + name);
        int width = image.getWidth(), height = image.getHeight();
        int biggest = 0, blankRows = 0, x = 0, top = 0;
        for (int y = 0; y < height / 4; y++) {
            // A corner cutout can put the entire pill on one side of the screen.
            int left = 0, right = width;
            while (left < width && !black(image, left, y)) left++;
            while (right > left && !black(image, right - 1, y)) right--;
            int span = right - left;
            if (span >= width * 0.98) blankRows++;
            else if (y < height / 10 && span > biggest) {
                biggest = span;
                x = (left + right) / 2;
                top = y;
            }
        }
        if (blankRows > height / 100) throw new AssertionError("Black capture band in " + name);
        if (biggest < width / 8) throw new AssertionError("Pill missing from " + name);
        if (name.equals("reset")) {
            java.nio.file.Files.writeString(java.nio.file.Path.of("player-target.txt"), x + " " + top + "\n");
        }
        System.out.println(name + " · pill span " + biggest + " px, black rows " + blankRows);
        return biggest;
    }

    public static void main(String[] args) throws Exception {
        int normal = measure("music"), narrow = measure("narrow");
        int wide = measure("wide"), reset = measure("reset");
        if (narrow >= normal || wide <= normal || Math.abs(reset - normal) > 6) {
            throw new AssertionError("Music width did not follow the slider and reset");
        }
    }
}
