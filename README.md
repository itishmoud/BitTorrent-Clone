# BitTorrent-Clone (Java)

A decentralized, multi-threaded BitTorrent client built from scratch in pure Java with **zero external dependencies**. Implements the core BitTorrent Peer Wire Protocol (**BEP 0003**) and the trackerless Kademlia Mainline DHT (**BEP 0005**) over raw TCP and UDP sockets.

## Core Features

* **Binary Bencode Engine (`BencodeParser` & `BencodeEncoder`):** Recursive descent decoder and lexicographically sorted encoder operating directly on raw `byte[]` buffers to prevent UTF-8 corruption of binary SHA-1 hashes.
* **Cryptographic Integrity:** Slices raw `info` dictionary bytes directly during parsing to compute the 20-byte SHA-1 `info_hash`, and verifies every downloaded piece against its `.torrent` SHA-1 digest before committing to disk.
* **Trackerless Peer Discovery (Kademlia DHT):** Communicates over raw UDP (`DatagramSocket`) using Bencoded KRPC messages (`ping`, `get_peers`), transaction ID matching, and 160-bit XOR-distance iterative routing to locate live swarm peers without a central tracker. Includes an HTTP tracker client (`TrackerClient`) as a fallback.
* **Peer Wire Protocol State Machine:** Handles 68-byte TCP handshakes, length-prefixed framing (`KEEP_ALIVE`, `CHOKE`, `UNCHOKE`, `INTERESTED`, `HAVE`, `BITFIELD`, `REQUEST`, `PIECE`), 16 KB block transfers, and super-seeder compatibility.
* **Concurrent Swarm Downloader & Disk Resume:** Coordinates a 20-thread worker pool through a synchronized `PieceManager`, writing out-of-order verified pieces directly to byte offsets via `RandomAccessFile` and automatically scanning existing disk data to resume interrupted downloads.
* **Multi-Threaded TCP Seeding Server (`SeedServer`):** Listens for incoming peer connections, validates handshakes, advertises owned pieces via `BITFIELD`, unchokes interested leechers, and serves verified 16 KB blocks straight from disk alongside active downloads.

## Architecture

```text
src/
├── Main.java                 # Unified CLI entry point (DHT + swarm downloader + live SeedServer)
├── DhtTest.java              # Standalone UDP Kademlia DHT peer-discovery test
├── SeedTest.java             # End-to-end localhost loopback seeding & SHA-1 verification test
├── model/
│   ├── BencodeElement.java   # Marker interface for polymorphic Bencode trees
│   ├── BencodeString.java    # Raw byte-string container
│   ├── BencodeInteger.java   # 64-bit integer container
│   ├── BencodeList.java      # Ordered list container
│   ├── BencodeDictionary.java# Order-preserving dictionary container
│   ├── TorrentMetadata.java  # Structured torrent metadata & SHA-1 info_hash generator
│   ├── Peer.java             # IPv4 + port peer model
│   └── DhtNode.java          # 160-bit DHT router node with XOR distance calculation
├── parser/
│   ├── BencodeParser.java    # Byte-level Bencode decoder + raw info slice extractor
│   └── BencodeEncoder.java   # Spec-compliant sorted Bencode serializer
├── network/
│   ├── TrackerClient.java    # HTTP tracker announce client + 6-byte compact peer unpacker
│   ├── PeerConnection.java   # Raw TCP socket client, 68-byte handshake & wire framing
│   ├── PeerMessage.java      # BitTorrent wire message IDs and payload wrapper
│   └── DhtClient.java        # UDP KRPC client & XOR-prioritized iterative DHT lookup
└── swarm/
    ├── PieceManager.java     # Thread-safe piece scheduler, SHA-1 verifier, disk resume & bitfield builder
    ├── PeerWorker.java       # Per-peer worker thread with automatic piece release on choke/drop
    └── SeedServer.java       # Multi-threaded TCP ServerSocket for uploading verified blocks