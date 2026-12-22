#!/usr/bin/env python3
"""Write synthetic class-A rows, each marked with whether the Python driver accepts it.
RealRunClassAXcheckOperatorTest then fails if Java refuses any row Python accepts (such a row would be final).
Usage: python3 -I xcheck_classa.py OUTPUT_FILE"""
import importlib.util
import itertools
import json
from pathlib import Path
import sys

_spec = importlib.util.spec_from_file_location("classa", Path(__file__).with_name("classa_score_driver.py"))
driver = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(driver)

SOURCE = "The synthetic source note says that water boils at one hundred degrees."
STEM = "Synthetic stem about boiling water here"
CHOICES = ["first synthetic choice", "second synthetic choice", "third synthetic choice", "fourth synthetic choice"]
# Text that normalizers commonly disagree about: odd spaces, symbols, case folding, astral characters.
ODD = "alpha beta gamma delta\u0085eps\u000bzeta “q” – x $y$ *z* `w` İSTANBUL STRAßE abcd\U0001F600ef ﬁne Ångstrom tail"
PACKETS = [
    dict(questionFormat="MCQ", question=STEM, choices=CHOICES, correctIndex=1, explanation="Synthetic explanation text"),
    dict(questionFormat="MULTI_SELECT", question=STEM, choices=CHOICES, correctIndices=[0, 2], explanation=None),
    dict(questionFormat="TRUE_FALSE", question=STEM, choices=["True", "False"], correctIndex=0, explanation="Why"),
    dict(questionFormat="IDENTIFICATION", question=STEM, choices=[], acceptableAnswers=["water"], explanation=None),
    dict(questionFormat="SHORT_ANSWER", question=ODD, choices=[], acceptableAnswers=["water"], explanation=None),
]
TYPES = [None, "WRONG_KEY", "KEY_NOT_DEFENSIBLE", "SECOND_DEFENSIBLE_ANSWER", "OTHER", "AMBIGUOUS_STEM",
         "CONTRADICTS_GENERATOR_INPUTS", "PARTLY_CORRECT_DISTRACTOR"]


def rows(question):
    choice = question["questionFormat"] in driver.CHOICE
    if choice:
        key = question.get("correctIndices") or [question["correctIndex"]]
        answers = [(ids, count) for ids in ([], key, sorted(set(key) | {3}), [3]) for count in (len(ids), len(ids) + 1)]
    else:
        answers = [(None, 0), (None, 1), (None, 2), (None, 2147483648), ([], 1)]
    for (ids, count), defend, critical, kind, ambiguity, grounding, borderline, evidence in itertools.product(
            answers, (True, False), (False, True), TYPES, ("NONE", "MINOR_WORDING", "MATERIAL"),
            ("GROUNDED", "CONTRADICTED"), (False, True), ("none", "generator", "input", "bad-input")):
        yield dict(schemaVersion=2, id="blind-00001", reviewerId="reviewer-P", invocationId="P-run", scorerRole="P",
                   factuallyCorrect="YES", grounding=grounding, critical=critical, criticalType=kind,
                   modeAlignment=4, cognitiveDemand=2, clarity=5, faithfulness=5,
                   distractorPlausibility=4 if choice else None, seriousGiveaway=False if choice else None,
                   giveawayPattern=None, defensibleChoiceIds=ids, defensibleAnswerCount=count,
                   keyDefensible=defend, ambiguityClass=ambiguity, borderline=borderline,
                   rationale=None if evidence == "none" else "synthetic reason",
                   rationaleQuote=None if evidence == "none" else question["question"],
                   rootCause={"none": None, "generator": "GENERATOR"}.get(evidence, "INPUT"),
                   inputSpanQuote={"input": SOURCE, "bad-input": "no such words anywhere"}.get(evidence))


def variants(question):
    """Score, schema and quote edge cases on top of one flagged row."""
    choice = question["questionFormat"] in driver.CHOICE
    base = next(r for r in rows(question) if accepted(question, r) and r["rationale"] is not None)
    for name, values in (("schemaVersion", (2.0, True, "2")), ("clarity", (0, 1, 2, 3.0, 6)),
                         ("faithfulness", (2, 3)), ("factuallyCorrect", ("NO", "UNVERIFIABLE", "")),
                         ("grounding", ("UNSUPPORTED",)), ("rationale", ("", " ", " ", 5)),
                         ("rootCause", ("OTHER", None)), ("borderline", (0, "no"))):
        for value in values:
            yield dict(base, **{name: value})
    if choice:
        for pattern in (None, "ABSOLUTE_WORDS", "NOPE"):
            for serious in (True, False):
                yield dict(base, seriousGiveaway=serious, giveawayPattern=pattern)
    text = question["question"]
    quotes = [text, text.upper(), text.lower(), "  " + text + "  ", text[:7], text[:8], "...".join((text[:12], text[-12:])),
              text[:12] + "…" + text[-12:], text.replace(" ", "\n\t"), text.replace(" ", " "),
              text.replace(" ", " "), text.replace(" ", " "), "abcd\U0001F600ef", "abc\U0001F600d...zzz",
              "no such quote at all", "", "........"]
    quotes += [text[i:i + 14] for i in range(0, max(1, len(text) - 14), 3)]
    for quote in quotes:
        yield dict(base, rationaleQuote=quote)


def accepted(question, row):
    try:
        # unescaped, as a scorer's reply arrives (literal line separators and all)
        driver.score_rows("```\n" + json.dumps(row, ensure_ascii=False) + "\n```", "P", {row["id"]: (question, [SOURCE])})
        return True
    except Exception:
        return False


def main(target):
    counts = {True: 0, False: 0}
    with open(target, "x", encoding="utf-8") as out:
        for number, question in enumerate(PACKETS):
            out.write(json.dumps(dict(question=question, sources=[SOURCE])) + "\n")
        for number, question in enumerate(PACKETS):
            for row in itertools.chain(rows(question), variants(question)):
                result = accepted(question, row)
                counts[result] += 1
                # the driver stores what it re-serializes, so compare exactly that text
                text = json.dumps(row, separators=(",", ":"), ensure_ascii=False)
                out.write(json.dumps(dict(packet=number, python=result, row=text)) + "\n")
    print(f"accepted={counts[True]} refused={counts[False]}")


if __name__ == "__main__":
    main(sys.argv[1])
