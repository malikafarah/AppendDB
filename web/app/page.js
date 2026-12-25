const REPOSITORY = "https://github.com/malikafarah/AppendDB";

// The log file after "SET a 1": a 4-byte file header, then one 27-byte record.
const FIELDS = [
  ["file", "41 44 42 02", "File header: ADB, format 2"],
  ["len", "00 00 00 13", "Body length: 19"],
  ["crc", "ed 06 cd fb", "CRC32 of the body"],
  ["op", "01", "Operation: SET"],
  ["len", "00 00 00 01", "Key length: 1"],
  ["key", "61", 'Key: "a"'],
  ["exp", "00 00 00 00 00 00 00 00", "Expiry: none"],
  ["len", "00 00 00 01", "Value length: 1"],
  ["val", "31", 'Value: "1"'],
];

const BYTES = FIELDS.flatMap(([kind, bytes]) => bytes.split(" ").map((byte) => [kind, byte]));
const ROWS = Array.from({ length: Math.ceil(BYTES.length / 8) }, (_, i) => BYTES.slice(i * 8, i * 8 + 8));

const FEATURES = [
  ["Append-only log", "Old records are never edited. Each change is added to the end of one file."],
  ["Sorted MemTable", "Every key and value is held in memory in sorted order, so reads never touch the file."],
  ["Synced writes", "A change is synced to disk before you see OK."],
  ["Crash recovery", "Every record has a checksum. On startup, the log is cut back to the last good record."],
  ["Compaction", "Live data is copied to a new file that atomically replaces the log. It also runs by itself when most records are outdated."],
  ["Expiring keys", "Add EX and a number of seconds to SET, and the key disappears after that time."],
  ["Thread safety", "A read-write lock lets reads overlap. Writes and compaction run alone."],
  ["TCP server", "Up to 16 clients on the same computer can share one database."],
];

const COMMANDS = [
  ["SET key value [EX seconds]", "Stores or replaces a value, optionally expiring", "OK"],
  ["GET key", "Looks up a key", "the value, or (not found)"],
  ["EXISTS key", "Checks whether a key is present", "true or false"],
  ["KEYS", "Lists all keys, sorted", "the keys, or (empty)"],
  ["DEL key", "Removes a key", "OK, or (not found)"],
  ["COMPACT", "Drops old records from the log", "OK (freed N bytes)"],
  ["EXIT", "Leaves the console or disconnects", "Bye."],
];

const RUN = `javac -d target/classes src/main/java/appenddb/*.java
java -cp target/classes appenddb.Main      # console
java -cp target/classes appenddb.Server    # server on port 7070`;

export default function Home() {
  return (
    <>
      <nav className="wrap">
        <span className="logo">AppendDB</span>
        <a href="#commands">Commands</a>
        <a href="#run">Run it</a>
        <a href={REPOSITORY}>GitHub</a>
      </nav>

      <main className="wrap">
        <header className="hero">
          <div>
            <h1>A key-value database that only ever appends</h1>
            <p className="lead">
              Written in Java. Every change becomes a new checksummed record at the end of one log file.
            </p>
            <div className="actions">
              <a className="button" href={REPOSITORY}>View the code</a>
              <a href="#run">Run it yourself</a>
            </div>
          </div>

          <figure className="dump">
            <figcaption><code>SET a 1</code> on a new log, byte for byte</figcaption>
            <div className="hex" aria-hidden="true">
              {ROWS.map((row, i) => (
                <div className="row" key={i}>
                  <span className="offset">{(i * 8).toString(16).padStart(4, "0")}</span>
                  {row.map(([kind, byte], j) => (
                    <span key={j} className={`byte ${kind}`}>{byte}</span>
                  ))}
                </div>
              ))}
            </div>
            <ol className="legend">
              {FIELDS.map(([kind, bytes, label], i) => (
                <li key={i}><i className={kind} />{label}</li>
              ))}
            </ol>
          </figure>
        </header>

        <section>
          <h2>What it does</h2>
          <dl className="features">
            {FEATURES.map(([title, text]) => (
              <div key={title}>
                <dt>{title}</dt>
                <dd>{text}</dd>
              </div>
            ))}
          </dl>
        </section>

        <section id="commands">
          <h2>Commands</h2>
          <div className="scroll">
            <table>
              <thead>
                <tr><th>Command</th><th>What it does</th><th>Reply</th></tr>
              </thead>
              <tbody>
                {COMMANDS.map(([command, effect, reply]) => (
                  <tr key={command}>
                    <td><code>{command}</code></td>
                    <td>{effect}</td>
                    <td><code>{reply}</code></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>

        <section id="run">
          <h2>Run it</h2>
          <p>You need Java 21 or later. From the project folder:</p>
          <pre>{RUN}</pre>
        </section>

        <section>
          <h2>The cost of safety</h2>
          <p>
            Syncing after every write is the slow part, and AppendDB syncs every write. Time per write
            with 64-byte records on one Windows machine:
          </p>
          <div className="bars">
            <span>Write only</span>
            <div><i style={{ width: "0.15%" }} /></div>
            <span>about 2.6 µs, 385,000 per second</span>
            <span>Write and sync</span>
            <div><i className="ours" style={{ width: "100%" }} /></div>
            <span>about 1.7 ms, 580 per second</span>
          </div>
        </section>

        <section>
          <h2>Limits</h2>
          <ul>
            <li>It is a learning-sized project with no passwords, so the server accepts local connections only.</li>
            <li>Only one program should use a log file at a time.</li>
            <li>Damage in the middle of the log removes every record after it.</li>
            <li>All data must fit in memory.</li>
          </ul>
        </section>

        <footer>AppendDB is written in Java and tested with JUnit.</footer>
      </main>
    </>
  );
}
