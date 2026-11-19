package network;

public class PeerMessage {
    public static final int KEEP_ALIVE = -1;
    public static final int CHOKE = 0;
    public static final int UNCHOKE = 1;
    public static final int INTERESTED = 2;
    public static final int NOT_INTERESTED = 3;
    public static final int HAVE = 4;
    public static final int BITFIELD = 5;
    public static final int REQUEST = 6;
    public static final int PIECE = 7;

    private final int id;
    private final byte[] payload;

    public PeerMessage(int id, byte[] payload) {
        this.id = id;
        this.payload = payload;
    }

    public int getId() { return id; }
    public byte[] getPayload() { return payload; }
}