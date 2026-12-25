"use client";

import { useEffect, useState } from "react";

// Each step is one command. Record sizes are the real ones: 25 bytes plus the key and value.
const STEPS = [
  { command: "SET city Delhi", reply: "OK", note: "A record is added to the end of the log." },
  { command: "SET name Asha", reply: "OK", note: "Another record. Memory keeps the keys sorted." },
  { command: "SET city Mumbai", reply: "OK", note: "The old city is not edited. It is just outdated now." },
  { command: "DEL name", reply: "OK", note: "Even a delete is a new record." },
  { command: "GET city", reply: "Mumbai", note: "Reads come from memory, not the file." },
  { command: "COMPACT", reply: "OK (freed 96 bytes)", note: "The log is rewritten with only the live data." },
];

const RECORDS = [
  { id: 1, op: "SET", key: "city", value: "Delhi", bytes: 34, added: 0, outdated: 2 },
  { id: 2, op: "SET", key: "name", value: "Asha", bytes: 33, added: 1, outdated: 3 },
  { id: 3, op: "SET", key: "city", value: "Mumbai", bytes: 35, added: 2 },
  { id: 4, op: "DEL", key: "name", value: "", bytes: 29, added: 3, outdated: 3 },
];

export default function Demo() {
  const [step, setStep] = useState(0);
  const [playing, setPlaying] = useState(true);

  useEffect(() => {
    // People who ask for less motion get a still picture they can step through.
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      setPlaying(false);
      setStep(3);
    }
  }, []);

  useEffect(() => {
    if (!playing) return;
    const timer = setTimeout(() => setStep((s) => (s + 1) % STEPS.length), step === STEPS.length - 1 ? 3600 : 2400);
    return () => clearTimeout(timer);
  }, [step, playing]);

  const compacted = step === 5;
  const log = RECORDS.filter((r) => r.added <= step && !(compacted && r.outdated !== undefined));
  const memory = [];
  if (step >= 0) memory.push(["city", step >= 2 ? "Mumbai" : "Delhi"]);
  if (step >= 1 && step < 3) memory.push(["name", "Asha"]);
  const size = 4 + log.reduce((sum, r) => sum + r.bytes, 0);
  const { command, reply, note } = STEPS[step];

  return (
    <div className="demo">
      <div className="terminal">
        <p key={step}>
          <span className="typed" style={{ "--chars": command.length }}>&gt; {command}</span>
          <span className="reply">{reply}</span>
        </p>
      </div>

      <div className="panes">
        <div className="pane">
          <h3>Log file <small>{size} bytes</small></h3>
          <ol>
            {log.map((r) => {
              const old = r.outdated !== undefined && step >= r.outdated;
              return (
                <li key={r.id} className={`record ${r.op === "DEL" ? "del" : "set"} ${old ? "old" : ""}`}>
                  <b>{r.op}</b>
                  <span>{r.key} {r.value}</span>
                  <small>{old ? "outdated" : `${r.bytes} B`}</small>
                </li>
              );
            })}
          </ol>
        </div>
        <div className="pane">
          <h3>Memory <small>sorted</small></h3>
          <ul>
            {memory.map(([key, value]) => (
              <li key={key + value} className="entry">
                <b>{key}</b>
                <span>{value}</span>
              </li>
            ))}
          </ul>
        </div>
      </div>

      <p className="note">{note}</p>
      <div className="controls">
        <button type="button" onClick={() => setPlaying(!playing)}>{playing ? "Pause" : "Play"}</button>
        {STEPS.map((s, i) => (
          <button
            type="button"
            key={s.command}
            className="dot"
            aria-label={`Step ${i + 1}: ${s.command}`}
            aria-current={i === step}
            onClick={() => { setStep(i); setPlaying(false); }}
          />
        ))}
      </div>
    </div>
  );
}
