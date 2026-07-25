# Example MapReduce Jobs

Each module below ships with a small sample input file under `src/main/resources/input.txt`.

- `wordcount`: counts words in plain text.
- `loggrep`: groups log lines by severity and counts them.
- `arraylookup`: rebuilds indexed arrays from comma-separated records.
- `termvector`: aggregates frequent terms per document.
- `invertedindex`: builds a word-to-document index.
- `selfjoin`: generates candidate joins from item sets.

Build one example with:

```bash
mvn -f examples/wordcount/pom.xml clean package -DskipTests
```

Repeat with `loggrep`, `arraylookup`, `termvector`, `invertedindex`, or `selfjoin`.