# AppendDB

A small key-value database in Java. Every change is appended to a log file, memory holds only the
position of each value, and the log can be compacted. It can be used from a console or over TCP.

## Running it

Requires Java 21 or later.

```
javac -d target/classes src/main/java/appenddb/*.java

java -cp target/classes appenddb.Main   [log-file]
java -cp target/classes appenddb.Server [port] [log-file]
```

The log file defaults to `appenddb.log` in the current folder, and the port to 7070. To set the log
file for the server, give the port too.

With Maven installed, `mvn test` runs the tests.

**Run only one program on a log file at a time.** Nothing prevents a second one from opening it, and
that can damage the log.

### Using the server

```
telnet localhost 7070      # or: ncat localhost 7070
```

- It accepts connections from the same computer only. There is no password.
- Send one command per line, in UTF-8. A line runs only once its newline arrives, so a command cut
  off by a disconnect is ignored.
- A line can be at most 1 MiB. A longer one closes the connection.
- It serves 16 clients at once. Further clients wait until one leaves.
- Press Ctrl+C to stop it.

## Commands

| Command | What it does | Reply |
|---|---|---|
| `SET key value` | Stores the value, replacing any earlier one | `OK` |
| `GET key` | Looks up a key | the value, or `(not found)` |
| `DEL key` | Removes a key | `OK`, or `(not found)` |
| `COMPACT` | Rewrites the log with only the live data | `OK (freed N bytes)` |
| `EXIT` | Ends the console program, or this client's connection | `Bye.` |

A mistake or a failed operation gets a reply starting with `ERROR:`.

- Command names are not case-sensitive. Keys are.
- A key cannot contain spaces.
- A value is the rest of the line, so it can contain spaces. Spaces at the start and end are dropped.

```
> SET city New Delhi
OK
> GET city
New Delhi
> DEL city
OK
> GET city
(not found)
```

The `>` prompt appears in the console only.

## Record format

The log is a sequence of records with nothing between them. Each `SET` or `DEL` adds one at the end,
and existing records are never edited. A `DEL` of a missing key writes nothing.

| Part | Field | Size in bytes | Contents |
|---|---|---|---|
| Header | body length | 4 | number of bytes in the body |
| Header | checksum | 4 | CRC32 of the body |
| Body | operation | 1 | `1` = set, `2` = delete |
| Body | key length | 4 | number of bytes in the key |
| Body | key | key length | UTF-8 text |
| Body | value length | 4 | number of bytes in the value, `0` for delete |
| Body | value | value length | UTF-8 text |

Numbers are big-endian integers. Lengths count bytes, not characters. Because every field has a known
length, keys and values need no separators or escaping.

`SET a 1` is stored as these 19 bytes:

```
00 00 00 0b   body length = 11
87 13 88 1c   CRC32 of the body
01            set
00 00 00 01   key length = 1
61            "a"
00 00 00 01   value length = 1
31            "1"
```

The format has no version number. Logs written before checksums were added look damaged to this
version and **are emptied when opened**.

## Durability and recovery

### Writing

A record is assembled in memory, written in one call and synced to disk before `OK` is returned. The
index is updated only after that succeeds. If the write or sync fails, the file is cut back to its
previous length.

### Opening the log

The database reads the log from the start and rebuilds its index, a map from each key to the position
and length of its value. A record is rejected if:

- the file ends before the header or body is complete,
- the body length is impossible, or
- the checksum does not match the body.

At the first rejected record, **the file is cut back to the end of the last good one**, and a warning
says how many bytes were removed. This handles a program or computer that stopped partway through a
write.

It also means that damage in the middle of the log removes every record after it, including good
ones. If that data matters, copy the file before opening it.

A record with a correct checksum but contents that cannot be understood, such as an unknown
operation, is treated differently: opening fails and the file is left unchanged.

Checksums are checked only while opening. `GET` reads just the value, so damage that happens while the
database is running is not noticed until the next start.

## Compaction

Overwritten and deleted records stay in the log until `COMPACT` removes them:

1. Write each live key and value to `<log>.compact`, next to the log.
2. Sync that file.
3. Close the log and atomically move the new file over it.
4. Reopen it and rebuild the index.

If the program stops before the move, the old log is still complete, and the leftover `.compact` file
is deleted at the next start. The move leaves either the old file or the new one, never a mixture.

The folder itself is not synced after the move. On some file systems, a power failure just after
`COMPACT` could bring back the old log and lose writes made since.

## Thread safety

One database can be shared between threads. Reads hold a read lock and can overlap. Writes,
compaction and closing hold the write lock and run alone, so reads wait while a write syncs or a
compaction runs.
