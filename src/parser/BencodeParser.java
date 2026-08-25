package parser;

import model.BencodeElement;
import model.BencodeString;
import model.BencodeInteger;
import model.BencodeList;
import model.BencodeDictionary;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;

public class BencodeParser {
    private String data;
    private int position;

    public BencodeParser(String data) {
        this.data = data;
        this.position = 0;
    }

    // The Master Router: Decides what type of data is coming next
    public BencodeElement parseNext() {
        char current = data.charAt(position);
        
        if (Character.isDigit(current)) {
            return parseString();
        } else if (current == 'i') {
            return parseInteger();
        } else if (current == 'l') {
            return parseList();
        } else if (current == 'd') {
            return parseDictionary(); // Replaced the throw exception line up next!");
        } else {
            throw new IllegalArgumentException("Unknown Bencode format at position " + position);
        }
    }

    // Parses strings formatted like "4:spam"
    public BencodeString parseString() {
        int colonIndex = data.indexOf(':', position);
        if (colonIndex == -1) {
            throw new IllegalArgumentException("Invalid string format: missing colon");
        }

        String lengthStr = data.substring(position, colonIndex);
        int length = Integer.parseInt(lengthStr);

        int stringStart = colonIndex + 1;
        String extractedText = data.substring(stringStart, stringStart + length);

        position = stringStart + length;

        return new BencodeString(extractedText);
    }

    // Parses integers formatted like "i3e"
    public BencodeInteger parseInteger() {
        if (data.charAt(position) != 'i') {
            throw new IllegalArgumentException("Invalid integer format: must start with 'i'");
        }

        int eIndex = data.indexOf('e', position);
        if (eIndex == -1) {
            throw new IllegalArgumentException("Invalid integer format: missing 'e'");
        }

        String numberStr = data.substring(position + 1, eIndex);
        long extractedNumber = Long.parseLong(numberStr);

        position = eIndex + 1;

        return new BencodeInteger(extractedNumber);
    }

    // Parses lists formatted like "l4:spami3ee"
    public BencodeList parseList() {
        position++; // Move past the opening 'l'
        List<BencodeElement> elements = new ArrayList<>();

        // Keep parsing elements until we hit the closing 'e'
        while (data.charAt(position) != 'e') {
            elements.add(parseNext()); // Dynamically parse the next item
        }

        position++; // Move past the closing 'e'
        return new BencodeList(elements);
    }
    // Parses dictionaries formatted like "d3:cow3:moo4:spami3ee"
    public BencodeDictionary parseDictionary() {
        position++; // Move past the opening 'd'
        Map<String, BencodeElement> map = new LinkedHashMap<>();

        // Keep parsing key-value pairs until we hit the closing 'e'
        while (data.charAt(position) != 'e') {
            // In Bencode, dictionary keys are ALWAYS strings
            BencodeString key = parseString();
            
            // The value can be anything, so we send it back through the master router
            BencodeElement value = parseNext();
            
            map.put(key.getValue(), value);
        }

        position++; // Move past the closing 'e'
        return new BencodeDictionary(map);
    }
}