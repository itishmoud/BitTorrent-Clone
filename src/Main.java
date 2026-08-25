import model.BencodeDictionary;
import parser.BencodeParser;

public class Main {
    public static void main(String[] args) {
        // A dictionary mapping "cow"-> "moo", and "spam" -> 3
        String dictTestData = "d3:cow3:moo4:spami3ee"; 
        
        System.out.println("Raw dict data fed to parser: " + dictTestData);
        
        BencodeParser parser = new BencodeParser(dictTestData);
        
        try {
            BencodeDictionary result = (BencodeDictionary) parser.parseNext();
            System.out.println("Success! Extracted Dictionary: " + result.getMap());
        } catch (Exception e) {
            System.out.println("Something went wrong: " + e.getMessage());
        }
    }
}