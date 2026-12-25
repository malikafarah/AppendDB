# AppendDB

A small key-value database built using Java. It stores every change in an append-only log file, keeps the current data in a sorted in-memory table (the MemTable), and supports log compaction.

AppendDB can be used through:

- a **web app** with accounts, where each person sees only their own keys
- a **desktop window** (Java Swing)
- a **command-line console**
- a **TCP server**

There is also a landing page in `web/` that introduces the project and links to the web app.

---

## 1. Requirements

- Java 21 or later.
- Maven (optional, for the database tests). The web app brings its own Maven wrapper.
- Node.js (only for the landing page).

## 2. Running AppendDB

### Compile the project

```bash
javac -d target/classes src/main/java/appenddb/*.java
```

### Run the console application

```bash
java -cp target/classes appenddb.Main
```

You can optionally provide a custom log file:

```bash
java -cp target/classes appenddb.Main mydata.log
```

### Run the TCP server

```bash
java -cp target/classes appenddb.Server
```

You can optionally provide a port and log file:

```bash
java -cp target/classes appenddb.Server 9090 mydata.log
```

### Run the GUI

```bash
java -cp target/classes appenddb.Gui
```

A window for browsing, searching, saving, deleting and compacting, with one-click expiry times (1 minute, 1 hour, 1 day) and live countdowns. Shortcuts: Enter or Ctrl+S saves, Ctrl+N starts a new key, Ctrl+F searches, and Delete removes the selected key after asking. You can pass a log file as an argument. Selecting a key shows the seconds it has left. Saving keeps that expiry unless you change the box; clear it to make the key permanent.

### Run the web app

A browser version with accounts: each person registers with a username and password (or uses Google), then adds, edits and deletes their own keys. Expiry can be set with one click: Never, 1 min, 1 hour or 1 day. Editing a key keeps its expiry unless you change it.

On the dashboard, **Quick add** saves a key and value without opening another page, **Copy** puts a text value on the clipboard, and pressing `/` jumps to search.

The **menu** switches between all keys, text, images and expiring keys, and opens the new-key page. The dashboard lists your keys; creating and editing happen on a separate page. You can also search key names and text, and sort by name, time left or size.

**Collections** group related keys. Give a key a collection, such as `shop`, and it is stored as `shop:city`. Open a collection to see only its keys, or delete it as a whole. Any key written as `name:rest` is grouped the same way, so `school:city` and `shop:city` stay separate.

A value can also be an image (PNG, JPEG, GIF or WebP, up to 2 MB). Each user can store 20 MB in total. Images are kept in the same log as Base64 text, which makes them about a third larger and, like all data, holds them in memory. Image uploads are only in the web app.

```bash
cd webapp
./mvnw spring-boot:run
```

Then open `http://localhost:8080`. In PowerShell use `.\mvnw spring-boot:run`. Data and password hashes are stored in `webapp/web.log`, separate from `appenddb.log`. The app accepts connections from this computer only; add HTTPS before changing that.

#### Sign in with Google

1. In [Google Cloud Console](https://console.cloud.google.com), create an OAuth client of type **Web application**.
2. Add the authorised redirect URI `http://localhost:8080/login/oauth2/code/google`, and the same path on your own domain if you deploy it.
3. Create `webapp/secrets.properties` (git ignores it):

```
GOOGLE_CLIENT_ID=your-client-id
GOOGLE_CLIENT_SECRET=your-client-secret
```

Restart the web app and the Google button appears. A Google account and a password account are separate, each with its own data.

#### Sign-in limits

- Passwords need at least 8 characters and are stored only as hashes.
- Five wrong passwords for one username from one address block further tries for 15 minutes.
- One address can create 10 accounts per 15 minutes.

There is no password reset or account deletion yet, and no overall limit across all users. Values are not encrypted, so whoever runs the server can read them.

### Run the landing page

```bash
cd web
npm install
npm run dev
```

Then open `http://localhost:3000`. It links to the web app at `http://localhost:8080`; set `NEXT_PUBLIC_APP_URL` when building to point somewhere else, and `appenddb.landing-url` in the web app for the link back.

### Put the web app online

These steps have not been tried on a real deployment yet.

1. Build a runnable file: in `webapp`, run `./mvnw package`.
2. Start it on the computer that will host it, with a data file in a folder of its own:

```bash
java -jar target/webapp-1.0-SNAPSHOT.jar --appenddb.data-file=/path/to/web.log --server.servlet.session.cookie.secure=true
```

3. Keep it listening on this computer only, and put HTTPS in front of it, for example with a [Cloudflare Tunnel](https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/) pointing your domain at `http://localhost:8080`.
4. For Google sign-in, add `https://your-domain/login/oauth2/code/google` to the OAuth client. `secrets.properties` is read from the folder you start the app in.
5. The landing page is static: build `web` with `NEXT_PUBLIC_APP_URL` set to your app's address and publish `web/out`. Pass `--appenddb.landing-url` to the app for the link back.

Anyone who can reach the site can register, so read [Sign-in limits](#sign-in-limits) first. The TCP server has no password; keep it off the internet.

### Back up

The log file holds everything, including accounts, so copying it is a backup. Keep the copies private. For example, to store one in a private [Cloudflare R2](https://developers.cloudflare.com/r2/) bucket:

```bash
npm install -g wrangler
wrangler login
wrangler r2 object put your-bucket/web-2026-12-26.log --file /path/to/web.log --remote
```

To restore, stop the app, put the copy where the data file was, and start it again. R2 is only for copies: the app needs its live log on a local disk.

### Default settings

| Setting | Default |
|---|---|
| Log file | `appenddb.log` |
| TCP server port | `7070` |
| Web app port | `8080` |
| Web app data | `webapp/web.log` |
| Landing page port | `3000` |
| Java version | 21 or later |

### Run tests

Database tests, if Maven is installed:

```bash
mvn test
```

Web app tests:

```bash
cd webapp
./mvnw test
```

Only one program can use a log file at a time. While it is open, AppendDB holds a lock on `<log-file>.lock`, and a second console, server or GUI reports that the log is already in use. The empty lock file stays behind after closing; leave it there.

---

## 3. Using the TCP Server

Connect to the running server using:

```bash
telnet localhost 7070
```

Alternatively:

```bash
ncat localhost 7070
```

### Server rules

- Accepts connections only from the same computer.
- Does not require a password.
- Accepts one command per line.
- Commands must use UTF-8 encoding.
- A command runs only after its newline character arrives.
- If a client disconnects before sending the newline, the incomplete command is ignored.
- Maximum command size is 1 MiB (1,048,576 bytes).
- A command exceeding this limit causes the connection to close.
- Supports up to 16 simultaneous clients. Additional clients wait until an existing client disconnects.
- Press `Ctrl+C` to stop the server.

---

## 4. Available Commands

AppendDB supports these commands.

| Command | Description | Response |
|---|---|---|
| `SET key value [EX seconds]` | Stores a value or replaces an existing value, optionally expiring | `OK` |
| `GET key` | Retrieves a value | Value or `(not found)` |
| `EXISTS key` | Checks whether a key is present | `true` or `false` |
| `KEYS` | Lists all keys on one line, sorted | the keys, or `(empty)` |
| `DEL key` | Deletes a key | `OK` or `(not found)` |
| `COMPACT` | Removes unnecessary old records | `OK (freed N bytes)` |
| `EXIT` | Exits the console or disconnects the client | `Bye.` |

### 4.1 SET

Stores a key-value pair.

```text
SET city New Delhi
```

Response:

```text
OK
```

If the key already exists, the new value replaces the old value logically. A new record is appended to the log; the old record is not modified.

To make a key expire, add `EX` and a number of seconds:

```text
SET session abc123 EX 60
```

After 60 seconds, `GET`, `EXISTS`, `KEYS` and `DEL` treat the key as missing, and compaction removes it.
The log stores the moment of expiry, so restarting does not restart the countdown. A later `SET`
without `EX` removes the expiry. Because a final `EX <number>` is read as an option, a value ending
that way cannot be stored by command.

### 4.2 GET

Retrieves the value associated with a key.

```text
GET city
```

Response:

```text
New Delhi
```

If the key does not exist:

```text
(not found)
```

### 4.3 DEL

Deletes a key from the database.

```text
DEL city
```

Response:

```text
OK
```

If the key does not exist:

```text
(not found)
```

Deletion is performed by appending a DELETE record to the log. The old record remains in the file until compaction.

If the key does not exist, no new record is written.

### 4.4 COMPACT

Removes old or deleted records that are no longer needed.

For example, the log might contain:

```text
SET city Delhi
SET city Mumbai
SET age 20
DEL age
```

Only the latest active data is required.

After compaction:

```text
SET city Mumbai
```

The response indicates how many bytes were freed:

```text
OK (freed N bytes)
```

### 4.5 EXIT

Ends the console application or disconnects the current server client.

```text
EXIT
```

Response:

```text
Bye.
```

### Command rules

- Command names are case-insensitive. For example, `SET`, `set`, and `Set` work.
- Keys are case-sensitive. For example, `city` and `City` are different keys.
- Keys cannot contain spaces.
- Values can contain spaces.
- Spaces at the beginning and end of values are removed.
- Each command must be entered on a separate line.
- Errors and failed operations return a response beginning with `ERROR:`.

### Example session

```text
> SET city New Delhi
OK

> GET city
New Delhi

> DEL city
OK

> GET city
(not found)

> EXIT
Bye.
```

The `>` prompt appears only in the console application, not in TCP connections.

---

## 5. How AppendDB Stores Data

AppendDB uses an **append-only log**.

This means every SET or DELETE operation creates a new record at the end of the file.

Existing records are never directly edited.

For example:

Initially:

```text
SET city Delhi
```

The log contains:

```text
SET city Delhi
```

After updating the city:

```text
SET city Mumbai
```

The log contains:

```text
SET city Delhi
SET city Mumbai
```

Both records remain in the file, but the latest record determines the current value.

When `GET city` is executed, the database returns `Mumbai`.

This approach makes writing simpler because the database does not need to search for and modify old records.

---

## 6. Record Format

The log file stores records in binary format rather than ordinary readable text.

Every record contains two sections:

1. Header
2. Body

### 6.1 Record structure

| Section | Field | Size | Description |
|---|---|---:|---|
| Header | Body length | 4 bytes | Total number of bytes in the body |
| Header | Checksum | 4 bytes | CRC32 checksum of the body |
| Body | Operation | 1 byte | `1` for SET, `2` for DELETE |
| Body | Key length | 4 bytes | Number of bytes in the key |
| Body | Key | Variable | UTF-8 encoded key |
| Body | Expiry time | 8 bytes | Milliseconds since 1970 (UTC), `0` for no expiry |
| Body | Value length | 4 bytes | Number of bytes in the value |
| Body | Value | Variable | UTF-8 encoded value |

### 6.2 Operation field

The operation field identifies the type of record:

- `1` = SET
- `2` = DELETE

For DELETE records, the value length is always `0`.

### 6.3 Key and value lengths

Key and value lengths are measured in bytes, not characters.

AppendDB uses UTF-8 encoding.

For example:

- `A` occupies 1 byte.
- `₹` occupies 3 bytes.
- `😊` occupies 4 bytes.

Therefore, the database calculates the actual UTF-8 byte length instead of using the number of characters.

### 6.4 Why are lengths stored?

Each field has a known length, allowing the database to identify where one field ends and the next begins.

This means keys and values do not need separators or special escaping characters.

For example:

```text
Key = city
Value = New Delhi
```

The database stores:

```text
Key length   = 4
Key          = city

Value length = 9
Value        = New Delhi
```

### 6.5 Checksum

AppendDB uses CRC32 (Cyclic Redundancy Check) to detect accidental data corruption.

The checksum is calculated from the record's body.

When writing a record:

1. Construct the body.
2. Calculate its CRC32 checksum.
3. Store the body length and checksum in the header.
4. Write the complete record.

When reading a record:

1. Read the body.
2. Calculate its CRC32 again.
3. Compare it with the stored checksum.
4. Reject the record if the checksums do not match.

A checksum is used for error detection, not encryption or security.

### 6.6 Byte order

All integer fields are stored in big-endian format.

This means the most significant byte is stored first.

For example:

```text
Integer 1 = 00 00 00 01
```

Java's `RandomAccessFile.readInt()` and `writeInt()` use big-endian byte order by default.

### 6.7 Example record: SET a 1

The command:

```text
SET a 1
```

Is stored as a 27-byte record:

```text
00 00 00 13   Body length = 19 bytes
ed 06 cd fb   CRC32 checksum
01            Operation = SET
00 00 00 01   Key length = 1
61            Key = "a"
00 00 00 00 00 00 00 00   Expiry = none
00 00 00 01   Value length = 1
31            Value = "1"
```

The record has:

- 8 bytes of header.
- 19 bytes of body.
- 27 bytes in total.

### 6.8 File header and version

Every log starts with 4 bytes: the letters `ADB` and the format version, currently `2`. Records follow
it. A file with any other start is refused and left unchanged, so logs from earlier versions of
AppendDB cannot be opened. There is no converter.

---

## 7. Durability and Recovery

This section explains how AppendDB protects stored data and handles incomplete or corrupted records.

### 7.1 Writing data safely

Whenever a SET or DELETE operation is performed, AppendDB follows these steps:

1. **Prepare the record:** Convert the key and value into UTF-8 bytes and construct the binary record.
2. **Calculate the checksum:** Generate the CRC32 checksum of the body.
3. **Write the record:** Append the complete record to the log file in one write call.
4. **Sync the file:** Force the written data to be synchronized with the storage device.
5. **Update the MemTable:** Update the map only after the write and sync succeed.
6. **Return success:** Send `OK` to the user.

The MemTable is updated only after the data is successfully written and synced.

This prevents the database from reporting a successful operation when the corresponding record was not saved successfully.

If writing or syncing fails, AppendDB attempts to restore the file to its previous length by truncating the incomplete write.

### 7.2 Opening an existing log file

When AppendDB starts, it reads the existing log file from the beginning.

It rebuilds the MemTable by processing each record. The MemTable is a sorted map that holds, for each
key, its value and expiry time, or a marker saying it was deleted. `GET` is answered from this map
without reading the file, so all data must fit in memory.

For example:

```text
Log file:

SET name Malika
SET city Delhi
SET name Sarah
```

The MemTable will contain:

```text
city → Delhi
name → Sarah
```

The latest record for each key determines its current value.

### 7.3 When is a record considered damaged?

A record is rejected if:

1. The file ends before the complete header is available.
2. The file ends before the complete body is available.
3. The body length is invalid or impossible.
4. The calculated checksum does not match the stored checksum.

### 7.4 Recovery after an incomplete write

Suppose the computer suddenly shuts down while a record is being written.

The log might look like this:

```text
Record 1: Complete
Record 2: Complete
Record 3: Complete
Record 4: Incomplete
```

When AppendDB starts again:

1. It reads records from the beginning.
2. It validates each record.
3. It stops at the first rejected record.
4. It truncates the file to the end of the last valid record.
5. It displays a warning showing how many bytes were removed.

After recovery:

```text
Record 1: Complete
Record 2: Complete
Record 3: Complete
```

This prevents incomplete records from affecting the database.

**Important limitation:** If corruption occurs in the middle of the log, every record after that point is also removed, even if some later records are valid.

If the data is important, make a copy of the log before opening it.

### 7.5 Invalid contents versus corrupted records

There are two different situations:

**Situation 1: Corrupted record**

- The checksum is incorrect.
- The record is incomplete.
- The body length is invalid.

In this situation, the file is truncated to the last valid record.

**Situation 2: Valid checksum but invalid contents**

For example, the record contains an unknown operation number.

In this situation:

- Opening the database fails.
- The file is not modified.
- The invalid contents are not silently removed.

### 7.6 When are checksums verified?

Checksums are verified only when the database opens.

`GET` is answered from memory, so damage to the file while the database is running is not noticed
until the next restart.

---

## 8. Compaction

Because AppendDB never modifies old records, the log file continuously grows.

For example:

```text
SET city Delhi
SET city Mumbai
SET city Hyderabad
DEL city
SET age 20
```

Only the currently active data is needed.

The earlier city records and deleted city record are unnecessary.

**Compaction** solves this problem by rewriting the log file with only the latest active key-value pairs.

### 8.1 How compaction works

AppendDB performs four main steps:

**Step 1: Create a temporary file**

Creates a new file named:

```text
<log-file>.compact
```

This file is created in the same folder as the original log.

**Step 2: Write live records**

Copies only the currently active key-value pairs into the temporary file.

Old values and deleted records are excluded.

**Step 3: Sync and replace the original file**

- Synchronizes the temporary file to storage.
- Closes the original log file.
- Atomically moves the temporary file over the original log file.

An atomic move means the replacement happens as one operation rather than gradually mixing the old and new file contents.

**Step 4: Reopen the database**

Opens the new log file and rebuilds the MemTable.

### 8.2 What happens if the program crashes during compaction?

AppendDB is designed to protect the original log during compaction.

- If the program stops before the replacement happens, the original log remains complete.
- The incomplete or leftover `.compact` file is deleted when the database starts again.
- The atomic replacement ensures that the log is either the old file or the new file, never a mixture of both.

### 8.3 Compaction limitation

AppendDB synchronizes the temporary file before replacing the original file.

However, it does not synchronize the containing folder after the move.

Because of this, a power failure immediately after compaction could cause the old log file to reappear on some file systems.

If that happens, writes made since the previous compaction could be lost.

---

### 8.4 Automatic compaction

A `SET` or `DEL` also compacts the log when it has at least 1,000 records and more than half of them
are outdated: overwritten values, deleted values and the delete records. It runs under the write lock,
so that one command takes longer and other clients wait. If it fails, the change stays saved, a warning
is printed, and it is tried again after another 1,000 records.

Expired values are dropped by any compaction, but expiry alone does not count towards starting one.

---

## 9. Thread Safety

Thread safety allows multiple threads to use the same database without interfering with one another.

AppendDB uses a **Read-Write Lock** to control access.

There are two types of locks.

### 9.1 Read lock

Used by operations that only read data, such as:

```text
GET key
```

Multiple threads can hold the read lock simultaneously.

For example:

```text
Thread 1 → GET city
Thread 2 → GET age
Thread 3 → GET name
```

All three read operations can execute at the same time.

### 9.2 Write lock

Used by operations that modify the database:

- SET
- DEL
- COMPACT
- CLOSE

Only one write operation can execute at a time.

While a write operation is running:

- Other writes must wait.
- Reads must also wait.
- The current write operation gets exclusive access.

### 9.3 Why are locks necessary?

Without locks, multiple threads could modify the file or index simultaneously.

This could cause:

- Incorrect index entries.
- Conflicting writes.
- Inconsistent database state.
- Data corruption.

The Read-Write Lock prevents these problems.

### Thread safety summary

| Operation | Lock | Can run simultaneously? |
|---|---|---|
| GET | Read lock | Yes, with other reads |
| SET | Write lock | No |
| DEL | Write lock | No |
| COMPACT | Write lock | No |
| CLOSE | Write lock | No |

---

## 10. Important Concepts at a Glance

| Concept | Meaning |
|---|---|
| Key-value database | Stores data as key-value pairs |
| Append-only log | Every change is added to the end of the file |
| Binary storage | Stores records as bytes |
| UTF-8 | Converts text into bytes |
| Big-endian | Stores the most significant byte first |
| CRC32 | Detects accidental data corruption |
| MemTable | Sorted in-memory map of each key to its value, or to a deletion marker |
| Durability | Ensures successful writes are synchronized to storage |
| Recovery | Removes incomplete or corrupted records |
| Truncation | Cuts the file back to a specified length |
| Compaction | Rewrites the log using only live data |
| Atomic move | Replaces the old file without exposing a partially mixed file |
| TCP server | Allows clients to communicate with the database |
| Read-Write Lock | Allows concurrent reads but exclusive writes |

---

## 11. Project Summary

AppendDB is a lightweight Java-based key-value database that uses an append-only log for storing data.

It supports SET (with optional expiry), GET, EXISTS, KEYS, DEL, COMPACT and EXIT operations.

Every change is stored as a binary record containing a header, operation, key, value, and checksum.

The database keeps a MemTable, a sorted map in memory holding each key with its value or a deletion marker. Every change is logged before the map is updated.

When the database starts, it reads the log, validates records, checks checksums, and rebuilds the index. If it encounters an incomplete or corrupted record, it restores the file to the last valid record.

Compaction removes outdated records by writing the latest active data into a temporary file and atomically replacing the original log.

Finally, AppendDB uses Read-Write Locks to support safe access from multiple threads and can be used from a web app with accounts, a desktop window, a console or a TCP server.