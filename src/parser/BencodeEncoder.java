package parser;

import model.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class BencodeEncoder {

    public static byte[] encode(BencodeElement element) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        encodeElement(element, out);
        return out.toByteArray();
    }

    private static void encodeElement(BencodeElement element, ByteArrayOutputStream out) {
        if (element instanceof BencodeString) {
            byte[] bytes = ((BencodeString) element).getBytes();
            out.writeBytes((bytes.length + ":").getBytes(StandardCharsets.US_ASCII));
            out.writeBytes(bytes);

        } else if (element instanceof BencodeInteger) {
            long value = ((BencodeInteger) element).getValue();
            out.writeBytes(("i" + value + "e").getBytes(StandardCharsets.US_ASCII));

        } else if (element instanceof BencodeList) {
            out.write('l');
            for (BencodeElement item : ((BencodeList) element).getList()) {
                encodeElement(item, out);
            }
            out.write('e');

        } else if (element instanceof BencodeDictionary) {
            out.write('d');
            Map<String, BencodeElement> map = ((BencodeDictionary) element).getMap();

            // Bencode requires dictionary keys sorted lexicographically by raw bytes
            List<String> keys = new ArrayList<>(map.keySet());
            keys.sort((a, b) -> Arrays.compareUnsigned(
                    a.getBytes(StandardCharsets.UTF_8),
                    b.getBytes(StandardCharsets.UTF_8)
            ));

            for (String key : keys) {
                byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
                out.writeBytes((keyBytes.length + ":").getBytes(StandardCharsets.US_ASCII));
                out.writeBytes(keyBytes);
                encodeElement(map.get(key), out);
            }
            out.write('e');

        } else {
            throw new IllegalArgumentException("Unsupported BencodeElement: " + element.getClass());
        }
    }
}