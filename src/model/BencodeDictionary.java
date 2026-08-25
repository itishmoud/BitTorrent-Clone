package model;

import java.util.LinkedHashMap;
import java.util.Map;

public class BencodeDictionary implements BencodeElement {
    private final Map<String, BencodeElement> map;

    public BencodeDictionary(Map<String, BencodeElement> map) {
        this.map = map;
    }

    public Map<String, BencodeElement> getMap() {
        return map;
    }

    @Override
    public String toString() {
        return map.toString();
    }
}