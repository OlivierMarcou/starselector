package cam.img;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/** Écriture FITS minimale : image 2D 16 bits non signés (BZERO 32768). */
public class Fits {

    public static void save(Path file, short[] px, int w, int h,
                            String camera, double expSec, int gain, int offset, String bayer) throws IOException {
        var hd = new StringBuilder();
        card(hd, "SIMPLE", "T");
        card(hd, "BITPIX", "16");
        card(hd, "NAXIS", "2");
        card(hd, "NAXIS1", String.valueOf(w));
        card(hd, "NAXIS2", String.valueOf(h));
        card(hd, "BZERO", "32768");
        card(hd, "BSCALE", "1");
        card(hd, "EXPTIME", String.valueOf(expSec));
        card(hd, "GAIN", String.valueOf(gain));
        card(hd, "OFFSET", String.valueOf(offset));
        str(hd, "INSTRUME", camera);
        if (bayer != null) {
            str(hd, "BAYERPAT", bayer);
            card(hd, "XBAYROFF", "0");
            card(hd, "YBAYROFF", "0");
        }
        str(hd, "DATE-OBS", ZonedDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS")));
        hd.append(String.format("%-80s", "END"));
        while (hd.length() % 2880 != 0) hd.append(' ');

        try (var out = new BufferedOutputStream(Files.newOutputStream(file), 1 << 20)) {
            out.write(hd.toString().getBytes(StandardCharsets.US_ASCII));
            byte[] buf = new byte[px.length * 2];
            for (int i = 0; i < px.length; i++) {
                int v = (px[i] & 0xFFFF) - 32768;          // big-endian signé
                buf[2 * i] = (byte) (v >> 8);
                buf[2 * i + 1] = (byte) v;
            }
            out.write(buf);
            out.write(new byte[(2880 - buf.length % 2880) % 2880]);
        }
    }

    static void card(StringBuilder h, String k, String v) { h.append(String.format("%-8s= %20s%50s", k, v, "")); }
    static void str(StringBuilder h, String k, String v)  { h.append(String.format("%-8s= %-70s", k, "'" + v + "'")); }
}
