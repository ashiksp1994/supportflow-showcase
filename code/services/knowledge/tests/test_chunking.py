from knowledge.chunking import MAX_WORDS, OVERLAP, chunk


def test_splits_at_headings():
    chunks = chunk("Intro text\n# Reset password\nClick forgot.\n## Notes\n#hashtag is not a heading")
    assert [(c.heading, c.content) for c in chunks] == [
        (None, "Intro text"),
        ("Reset password", "Click forgot."),
        ("Notes", "#hashtag is not a heading"),
    ]


def test_long_sections_overlap():
    words = [f"w{i}" for i in range(MAX_WORDS + 10)]
    first, second = chunk(" ".join(words))
    assert first.content.split() == words[:MAX_WORDS]
    assert second.content.split() == words[MAX_WORDS - OVERLAP:]


def test_empty_sections_are_dropped():
    assert chunk("# Only a heading\n\n") == []
