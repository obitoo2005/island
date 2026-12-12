import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Check real captures of the centered sample player against the dark grey settings page. */
final class CheckCapture {
    private static boolean black(BufferedImage image, int x, int y) {
        int rgb = image.getRGB(x, y);
        return (rgb & 0xf8f8f8) == 0;
    }

    private static int measure(String name) throws Exception {
        BufferedImage image = ImageIO.read(new File("previews/" + name + ".png"));
        if (image == null) throw new AssertionError("No capture for " + name);
        int width = image.getWidth(), height = image.getHeight();
        int biggest = 0, blankRows = 0;
        for (int y = 0; y < height / 4; y++) {
            int left = width / 2, right = left;
            while (left > 0 && black(image, left - 1, y)) left--;
            while (right < width && black(image, right, y)) right++;
            int span = right - left;
            if (span >= width * 0.98) blankRows++;
            else if (y < height / 10) biggest = Math.max(biggest, span);
        }
        if (blankRows > height / 100) throw new AssertionError("Black capture band in " + name);
        if (biggest < width / 8) throw new AssertionError("Pill missing from " + name);
        System.out.println(name + " · center span " + biggest + " px, black rows " + blankRows);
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
