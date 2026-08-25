package model;

public class BencodeInteger implements BencodeElement {
    private final long value;

    public BencodeInteger(long value) {
        this.value = value;
    }

    public long getValue() {
        return value;
    }

    @Override
    public String toString() {
        return String.valueOf(value);
    }
}