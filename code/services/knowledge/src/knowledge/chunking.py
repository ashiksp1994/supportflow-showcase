"""Splits a Markdown article into overlapping, heading-aware pieces small enough to embed and cite."""

import re
from dataclasses import dataclass

# ponytail: words stand in for tokens (~300 words ≈ 400 tokens); use a tokenizer if chunk size needs precision.
MAX_WORDS = 300
OVERLAP = 50  # a sentence cut at a boundary still appears whole in one of the two chunks

_HEADING = re.compile(r"^#{1,6}\s+(.*)")


@dataclass(frozen=True)
class Chunk:
    heading: str | None
    content: str


def chunk(body: str) -> list[Chunk]:
    sections: list[tuple[str | None, list[str]]] = [(None, [])]
    for line in body.splitlines():
        if m := _HEADING.match(line):
            sections.append((m.group(1).strip(), []))
        else:
            sections[-1][1].append(line)

    chunks = []
    for heading, lines in sections:
        words = " ".join(lines).split()
        for start in range(0, max(len(words) - OVERLAP, 1), MAX_WORDS - OVERLAP):
            if piece := words[start:start + MAX_WORDS]:
                chunks.append(Chunk(heading, " ".join(piece)))
    return chunks
