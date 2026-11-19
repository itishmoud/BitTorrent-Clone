package parser;

import model.BencodeElement;
import model.BencodeString;
import model.BencodeInteger;
import model.BencodeList;
import model.BencodeDictionary;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class BencodeParser {
    private byte[] data;
    private int position;
    private byte[] rawInfoBytes; // Stores exact raw bytes of the 'info' dictionary

    public BencodeParser(byte[] data) {
        this.data = data;
        this.position = 0;
    }

    public byte[] getRawInfoBytes() {
        return rawInfoBytes;
    }

    public BencodeElement parseNext() {
        char current = (char) data[position];
        
        if (Character.isDigit(current)) {
            return parseString();
        } else if (current == 'i') {
            return parseInteger();
        } else if (current == 'l') {
            return parseList();
        } else if (current == 'd') {
            return parseDictionary(); 
        } else {
            throw new IllegalArgumentException("Unknown Bencode format at position " + position);
        }
    }

    public BencodeString parseString() {
        int colonIndex = position;
        while (data[colonIndex] != ':') {
            colonIndex++;
        }

        String lengthStr = new String(data, position, colonIndex - position, StandardCharsets.UTF_8);
        int length = Integer.parseInt(lengthStr);

        int stringStart = colonIndex + 1;
        byte[] extractedBytes = new byte[length];
        System.arraycopy(data, stringStart, extractedBytes, 0, length);

        position = stringStart + length;
        return new BencodeString(extractedBytes);
    }

    public BencodeInteger parseInteger() {
        if ((char) data[position] != 'i') {
            throw new IllegalArgumentException("Invalid integer format: must start with 'i'");
        }

        int eIndex = position;
        while (data[eIndex] != 'e') {
            eIndex++;
        }

        String numberStr = new String(data, position + 1, eIndex - (position + 1), StandardCharsets.UTF_8);
        long extractedNumber = Long.parseLong(numberStr);

        position = eIndex + 1;
        return new BencodeInteger(extractedNumber);
    }

    public BencodeList parseList() {
        position++; 
        List<BencodeElement> elements = new ArrayList<>();

        while ((char) data[position] != 'e') {
            elements.add(parseNext());
        }

        position++; 
        return new BencodeList(elements);
    }

    public BencodeDictionary parseDictionary() {
        position++; 
        Map<String, BencodeElement> map = new LinkedHashMap<>();

        while ((char) data[position] != 'e') {
            BencodeString keyObj = parseString();
            String key = new String(keyObj.getBytes(), StandardCharsets.UTF_8);

            int valueStart = position;
            BencodeElement value = parseNext();
            int valueEnd = position;

            // Capture the exact raw bytes of the top-level 'info' dictionary
            if (key.equals("info") && rawInfoBytes == null) {
                rawInfoBytes = Arrays.copyOfRange(data, valueStart, valueEnd);
            }

            map.put(key, value);
        }

        position++; 
        return new BencodeDictionary(map);
    }
}