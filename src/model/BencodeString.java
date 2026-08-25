package model;

public class BencodeString implements BencodeElement {
    private final String value;

    public BencodeString(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    @Override
    public String toString() {
        return value;
    }
}