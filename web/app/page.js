const REPOSITORY = "https://github.com/malikafarah/AppendDB";

// The bytes that "SET a 1" writes to disk, field by field.
const RECORD = [
  { bytes: "00 00 00 0b", label: "body length: 11", kind: "len" },
  { bytes: "87 13 88 1c", label: "CRC32 of the body", kind: "crc" },
  { bytes: "01", label: "set", kind: "op" },
  { bytes: "00 00 00 01", label: "key length", kind: "len" },
  { bytes: "61", label: 'key "a"', kind: "key" },
  { bytes: "00 00 00 01", label: "value length", kind: "len" },
  { bytes: "31", label: 'value "1"', kind: "val" },
];

const FEATURES = [
  ["Append-only log", "Memory holds each key and where its value sits in the file. Values stay on disk."],
  ["Crash recovery", "Every record has a checksum. On startup, the log is cut back to the last good record."],
  ["Compaction", "Live data is copied to a new file, which atomically replaces the old log."],
  ["Thread safety", "A read-write lock lets reads overlap. Writes and compaction run alone."],
  ["TCP server", "Several clients on the same computer can share one database."],
  ["Synced writes", "A change is synced to disk before you see OK."],
];

const COMMANDS = [
  ["SET key value", "Stores or replaces a value", "OK"],
  ["GET key", "Looks up a key", "the value, or (not found)"],
  ["DEL key", "Removes a key", "OK, or (not found)"],
  ["COMPACT", "Drops old records from the log", "OK (freed N bytes)"],
  ["EXIT", "Leaves the console or disconnects", "Bye."],
];

const RUN = `javac -d target/classes src/main/java/appenddb/*.java
java -cp target/classes appenddb.Main      # console
java -cp target/classes appenddb.Server    # server on port 7070`;

export default function Home() {
  return (
    <main>
      <header>
        <h1>AppendDB</h1>
        <p className="lead">
          A small key-value database in Java. It never edits old data: every change is a new record
          at the end of one log file.
        </p>
        <a className="button" href={REPOSITORY}>View the code</a>
        <a href="#run">Run it yourself</a>
      </header>

      <figure>
        <div className="record">
          {RECORD.map((field, i) => (
            <div key={i} className={`field ${field.kind}`}>
              <b>{field.bytes}</b>
              <span>{field.label}</span>
            </div>
          ))}
        </div>
        <figcaption>Everything <code>SET a 1</code> writes to disk: 19 bytes.</figcaption>
      </figure>

      <section>
        <h2>What it does</h2>
        <div className="features">
          {FEATURES.map(([title, text]) => (
            <div key={title}>
              <h3>{title}</h3>
              <p>{text}</p>
            </div>
          ))}
        </div>
      </section>

      <section>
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
                  <td>{reply}</td>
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
        <p>Syncing after every write is the slow part. With 64-byte records on one Windows machine:</p>
        <div className="scroll">
          <table>
            <thead>
              <tr><th>Mode</th><th>Time per write</th><th>Writes per second</th></tr>
            </thead>
            <tbody>
              <tr><td>Write only</td><td>about 2.6 µs</td><td>about 385,000</td></tr>
              <tr><td>Write and sync</td><td>about 1.7 ms</td><td>about 580</td></tr>
            </tbody>
          </table>
        </div>
        <p>AppendDB syncs every write.</p>
      </section>

      <section>
        <h2>Limits</h2>
        <ul>
          <li>It is a learning-sized project with no passwords, so the server accepts local connections only.</li>
          <li>Only one program should use a log file at a time.</li>
          <li>Damage in the middle of the log removes every record after it.</li>
          <li>All keys must fit in memory.</li>
        </ul>
      </section>

      <footer>AppendDB is written in Java and tested with JUnit.</footer>
    </main>
  );
}
