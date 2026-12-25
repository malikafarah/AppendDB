import { Fraunces, Roboto, Roboto_Mono } from "next/font/google";
import "./globals.css";

const heading = Fraunces({ subsets: ["latin"], variable: "--font-heading" });
const mono = Roboto_Mono({ subsets: ["latin"], weight: ["400", "500"], variable: "--font-mono" });
const sans = Roboto({ subsets: ["latin"], weight: ["400", "500", "700"], variable: "--font-sans" });

export const metadata = {
  title: "AppendDB key-value database",
  description:
    "A small key-value database in Java built on an append-only log, with checksums, crash recovery, compaction and a TCP server.",
};

export default function RootLayout({ children }) {
  return (
    <html lang="en" className={`${heading.variable} ${mono.variable} ${sans.variable}`}>
      <body>{children}</body>
    </html>
  );
}
