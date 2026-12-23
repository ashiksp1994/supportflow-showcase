"""Chat model access. Groq (or any OpenAI-compatible API) in real use; a scripted fake offline and in tests."""

import json
import re
from dataclasses import dataclass
from typing import Protocol

# Structured output: the model must answer with exactly this JSON shape.
ANSWER_SCHEMA = {
    "type": "object",
    "properties": {
        "answerable": {"type": "boolean"},
        "reply": {"type": "string"},
        # A required field is followed far more reliably than "put [n] in the text" (seen live with gpt-oss-20b).
        "citations": {"type": "array", "items": {"type": "integer"}},
    },
    "required": ["answerable", "reply", "citations"],
    "additionalProperties": False,
}


# AP-1 / AI-4: one call returns the summary and the proposed actions. Strict mode needs every field present, so
# fields an action type doesn't use come back empty ("" or 0); analysis.py checks them against the catalogue.
ANALYSIS_SCHEMA = {
    "type": "object",
    "properties": {
        "summary": {"type": "string"},
        "actions": {"type": "array", "items": {
            "type": "object",
            "properties": {
                "type": {"type": "string", "enum": ["SET_PRIORITY", "SET_PENDING", "ESCALATE", "SERVICE_CREDIT"]},
                "priority": {"type": "string", "enum": ["", "LOW", "NORMAL", "HIGH", "URGENT"]},
                "percent": {"type": "integer"},
                "reason": {"type": "string"},
                "citations": {"type": "array", "items": {"type": "integer"}},
            },
            "required": ["type", "priority", "percent", "reason", "citations"],
            "additionalProperties": False,
        }},
    },
    "required": ["summary", "actions"],
    "additionalProperties": False,
}


# GDPR data minimisation: contact details add nothing to a reply draft, so they never leave for the (US) model.
_EMAIL = re.compile(r"[\w.+-]+@[\w-]+(?:\.[\w-]+)+")
# ponytail: any run of 9+ digits (spaces, dashes, dots, brackets allowed) counts as a phone number, so long order
# numbers are hidden too; add a phonenumbers-based check if drafts start missing order ids.
_PHONE = re.compile(r"(?<![\w(])[+(]?\d(?:[\d ().\-/]{7,})\d(?![\w])")


def redact(text: str) -> str:
    return _PHONE.sub("[phone]", _EMAIL.sub("[email]", text))


@dataclass(frozen=True)
class Completion:
    answerable: bool
    reply: str
    citations: list[int]
    model: str
    input_tokens: int
    output_tokens: int


@dataclass(frozen=True)
class Analysis:
    summary: str
    actions: list[dict]  # raw from the model: not trusted until analysis.py has checked them
    model: str
    input_tokens: int
    output_tokens: int


class ChatModel(Protocol):
    def complete(self, system: str, user: str) -> Completion: ...

    def analyze(self, system: str, user: str) -> Analysis: ...


class OpenAiCompatibleModel:
    def __init__(self, api_key: str, base_url: str, model: str):
        from openai import OpenAI
        self._client = OpenAI(api_key=api_key, base_url=base_url, max_retries=2, timeout=60)
        self._model = model

    def complete(self, system: str, user: str) -> Completion:
        answer, r = self._ask(system, user, "answer", ANSWER_SCHEMA)
        return Completion(answer["answerable"], answer["reply"], answer["citations"], r.model, *_usage(r))

    def analyze(self, system: str, user: str) -> Analysis:
        answer, r = self._ask(system, user, "analysis", ANALYSIS_SCHEMA)
        return Analysis(answer["summary"], answer["actions"], r.model, *_usage(r))

    def _ask(self, system: str, user: str, name: str, schema: dict):
        r = self._client.chat.completions.create(
            model=self._model,
            messages=[{"role": "system", "content": system}, {"role": "user", "content": redact(user)}],
            response_format={"type": "json_schema", "json_schema": {"name": name, "schema": schema, "strict": True}},
            reasoning_effort="low",
            temperature=0.2,
        )
        try:
            return json.loads(r.choices[0].message.content), r
        except (TypeError, ValueError) as e:  # a bad model answer is worth retrying, not a broken event
            raise RuntimeError(f"Model returned invalid JSON: {e}") from e


def _usage(r) -> tuple[int, int]:
    return (r.usage.prompt_tokens, r.usage.completion_tokens) if r.usage else (0, 0)


class FakeModel:
    """Answers with the first passage, cited as [1]. Enough to see the whole flow without a key."""

    def complete(self, system: str, user: str) -> Completion:
        first = re.search(r"^\[1\][^\n]*\n([^\n]+)", user, re.MULTILINE)  # passage [1]'s content line
        if not first:
            return Completion(False, "", [], "fake", 0, 0)
        return Completion(True, f"Thanks for reaching out. {first.group(1)} [1]", [1], "fake", len(user) // 4, 30)

    def analyze(self, system: str, user: str) -> Analysis:
        """Summary = the latest customer message, shortened. Words like "refund" or "down" propose an action."""
        latest = re.findall(r"^Customer: (.+)$", user, re.MULTILINE)[-1:] or [""]
        text = latest[0].lower()
        actions = []
        if any(w in text for w in ("down", "outage", "urgent")):
            actions.append({"type": "SET_PRIORITY", "priority": "URGENT", "percent": 0,
                            "reason": "The customer reports an outage.", "citations": []})
        if any(w in text for w in ("refund", "credit", "compensat")) and "[1]" in user:
            actions.append({"type": "SERVICE_CREDIT", "priority": "", "percent": 10,
                            "reason": "Policy allows a credit for this.", "citations": [1]})
        return Analysis(latest[0][:200], actions, "fake", len(user) // 4, 40)
