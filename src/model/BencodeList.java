package model;

import java.util.List;

public class BencodeList implements BencodeElement {
    private final List<BencodeElement> list;

    public BencodeList(List<BencodeElement> list) {
        this.list = list;
    }

    public List<BencodeElement> getList() {
        return list;
    }

    @Override
    public String toString() {
        return list.toString(); // This will help us print the list easily later
    }
}