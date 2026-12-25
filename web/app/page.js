import Demo from "./Demo";

const REPOSITORY = "https://github.com/malikafarah/AppendDB";
// The web app in ../webapp. Set NEXT_PUBLIC_APP_URL when building if it is hosted somewhere else.
const APP = process.env.NEXT_PUBLIC_APP_URL || "http://localhost:8080";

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
// Which field each byte belongs to, so a field and its legend line light up together.
const FIELD_OF = FIELDS.flatMap(([, bytes], i) => bytes.split(" ").map(() => i));
const ROWS = Array.from({ length: Math.ceil(BYTES.length / 8) }, (_, i) => BYTES.slice(i * 8, i * 8 + 8));

const FEATURES = [
  ["Append-only log", "Old records are never edited. Each change is added to the end of one file."],
  ["Sorted MemTable", "Every key and value is held in memory in sorted order, so reads never touch the file."],
  ["Synced writes", "A change is synced to disk before you see OK."],
  ["Crash recovery", "Every record has a checksum. On startup, the log is cut back to the last good record."],
  ["Compaction", "Live data is copied to a new file that atomically replaces the log. It also runs by itself when most records are outdated."],
  ["Expiring keys", "Add EX and a number of seconds to SET, and the key disappears after that time."],
  ["Thread safety", "A read-write lock lets reads overlap. Writes and compaction run alone."],
  ["One owner per log", "A lock stops a second program from opening the same log and damaging it."],
];

const CHAPTERS = [
  ["Save", "A value becomes a new record at the end of one log file."],
  ["Change", "The old record stays. The newer one below it wins."],
  ["Recover", "After a crash, the log is cut back to the last good record."],
  ["Compact", "Only live values are copied into a fresh file."],
];

const WAYS = [
  ["In the browser", "Web app", "Register or sign in with Google, then keep your own keys, with text or images as values, grouped into collections such as shop or school. Search, filter and sort them, or set them to expire. Other accounts cannot see them.", ["shop:city      Mumbai", "shop:owner     Asha", "school:term    Spring", "session        expires in 0:42", "logo           image, 18 KB"]],
  ["On your desktop", "Desktop window", "Browse and search keys, watch expiry countdowns, and confirm before anything is deleted.", ["Search: ci", "> city        New Delhi", "  session     0:59 left", "[ Save ]  [ Delete ]"]],
  ["In a terminal", "Console and server", "Type commands directly, or connect up to 16 clients over TCP on the same computer.", ["> SET city New Delhi", "OK", "> GET city", "New Delhi", "> COMPACT", "OK (freed 96 bytes)"]],
];

const QUESTIONS = [
  ["Is it free?", "Yes. It is free to use, and the code is on GitHub."],
  ["Can other people see my keys?", "Other accounts cannot. Whoever runs the server can, because values are not encrypted."],
  ["Is it ready for important data?", "Treat it as a learning project. The web app has no password reset or account deletion yet."],
  ["How much can it hold?", "All data has to fit in memory. In the web app each account can store 20 MB, with images up to 2 MB each."],
  ["What if the computer crashes?", "Every saved change was synced to disk first. A half-written record is removed at the next start. Damage in the middle of the log removes every record after it."],
  ["Can I open it to the internet?", "Not the TCP server: it has no password and accepts local connections only. Put the web app behind HTTPS."],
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
java -cp target/classes appenddb.Server    # server on port 7070
java -cp target/classes appenddb.Gui       # desktop window`;

export default function Home() {
  return (
    <>
      <header className="appbar">
        <nav className="wrap">
          <a className="logo" href="#top">AppendDB</a>
          <a className="link" href="#how">How it works</a>
          <a className="link" href="#commands">Commands</a>
          <a className="link" href="#questions">Questions</a>
          <a className="link" href={`${APP}/login`}>Log in</a>
          <a className="button" href={APP}>Open the web app</a>
        </nav>
      </header>

      <main>
        <div className="hero" id="top">
          <h1>AppendDB keeps every change and overwrites nothing</h1>
          <p>A small key-value database written in Java. Save a value in the browser, on your desktop or from a terminal.</p>
          <div className="actions">
            <a className="button" href={APP}>Open the web app</a>
            <a className="button outlined" href={REPOSITORY}>View the code</a>
          </div>
          <small>Free to use</small>
          <ul className="chips">
            <li>Java 21</li><li>CRC32 checksums</li><li>Synced writes</li><li>Automatic compaction</li>
          </ul>
        </div>

        <section id="how" className="sage push">
          <div className="wrap">
          <h2>See the log at work</h2>
          <Demo />
          <ol className="steps">
            {CHAPTERS.map(([title, text]) => (
              <li key={title}>
                <h3>{title}</h3>
                <p>{text}</p>
              </li>
            ))}
          </ol>
          </div>
        </section>

        <section className="sand bubbles">
          <div className="wrap">
          <h2>Use it your way</h2>
          <div className="cards">
            {WAYS.map(([title, name, text, lines]) => (
              <article className="card" key={name}>
                <h3>{name}</h3>
                <p>{text}</p>
                <pre aria-label={`Example, ${title.toLowerCase()}`}>{lines.join("\n")}</pre>
              </article>
            ))}
          </div>
          </div>
        </section>

        <section className="sea slant">
          <div className="wrap">
          <h2>Every byte accounted for</h2>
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
                  {FIELDS.map(([kind, , label], i) => (
                    <li key={i}><i className={kind} />{label}</li>
                  ))}
                </ol>
              </figure>
          </div>
        </section>

        <section className="mist waves">
          <div className="wrap">
          <h2>What keeps your data safe</h2>
          <dl className="cards">
            {FEATURES.map(([title, text]) => (
              <div className="card filled" key={title}>
                <dt>{title}</dt>
                <dd>{text}</dd>
              </div>
            ))}
          </dl>
          <p>Syncing after every write is the slow part. Time per write with 64-byte records on one Windows machine:</p>
          <div className="bars">
            <span>Write only</span>
            <div><i style={{ width: "0.15%" }} /></div>
            <span>about 2.6 µs, 385,000 per second</span>
            <span>Write and sync</span>
            <div><i style={{ width: "100%" }} /></div>
            <span>about 1.7 ms, 580 per second</span>
          </div>
          </div>
        </section>

        <section id="commands" className="clay expand">
          <div className="wrap">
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
          <h3 id="run">Run it yourself</h3>
          <p>You need Java 21 or later. From the project folder:</p>
          <pre className="terminal">{RUN}</pre>
          <pre className="terminal">{`cd webapp\n./mvnw spring-boot:run             # http://localhost:8080`}</pre>
          </div>
        </section>

        <section id="questions" className="moss fade">
          <div className="wrap">
          <h2>Questions</h2>
          <div className="questions">
            {QUESTIONS.map(([question, answer]) => (
              <details key={question}>
                <summary>{question}</summary>
                <p>{answer}</p>
              </details>
            ))}
          </div>
          </div>
        </section>
      </main>

      <footer>
        <div className="wrap">
          <span>AppendDB is written in Java and tested with JUnit.</span>
          <a href={REPOSITORY}>GitHub</a>
        </div>
      </footer>
    </>
  );
}
