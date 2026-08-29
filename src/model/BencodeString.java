package model;

import java.nio.charset.StandardCharsets;

public class BencodeString implements BencodeElement {
    private final byte[] value;

    public BencodeString(byte[] value) {
        this.value = value;
    }

    public byte[] getBytes() {
        return value;
    }

    // We can safely convert to text for debugging and printing
    @Override
    public String toString() {
        return new String(value, StandardCharsets.UTF_8);
    }
}