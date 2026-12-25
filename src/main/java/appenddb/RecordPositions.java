package appenddb;

/** Where a value sits in the log: the byte it starts at and how many bytes it has. */
record RecordPositions(long position, int length) {
}
