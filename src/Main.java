import model.BencodeDictionary;
import parser.BencodeParser;
import java.nio.file.Files;
import java.nio.file.Paths;

public class Main {
    public static void main(String[] args) {
        try {
            // 1. Read the entire .torrent file from the folder above src
            // Double-check this matches your exact filename!
            String filePath = "../ubuntu-26.04-desktop-amd64.iso.torrent"; 
            byte[] fileData = Files.readAllBytes(Paths.get(filePath));
            
            System.out.println("Successfully loaded file: " + fileData.length + " bytes.");

            // 2. Feed the raw bytes to your custom parser
            BencodeParser parser = new BencodeParser(fileData);
            BencodeDictionary torrentData = (BencodeDictionary) parser.parseNext();
            
            // 3. Print the top-level dictionary keys to prove we decoded it
            System.out.println("\nSuccess! Torrent File Keys Found:");
            System.out.println(torrentData.getMap().keySet());
            
        } catch (Exception e) {
            System.out.println("Something went wrong: " + e.getMessage());
        }
    }
}