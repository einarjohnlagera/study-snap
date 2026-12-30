import {
  getDisplayedQuizChoices,
  groupQuizItems,
  isEnumerationAnswerCorrect,
  isIdentificationAnswerCorrect,
  isMultiSelectSelectionCorrect,
  resolveEnumerationAcceptedAnswerGroups,
  resolveIdentificationAcceptedAnswers,
  resolveQuizCorrectAnswer,
  resolveQuizCorrectIndex,
  resolveMultiSelectCorrectIndices,
  sanitizeQuizChoiceText,
  sanitizeQuizChoiceTexts,
  serializeSelectedChoiceIndexRecord,
  serializeSelectedEnumerationAnswersRecord,
  serializeSelectedIdentificationAnswerRecord,
  toSelectedEnumerationAnswersRecord,
  toSelectedIdentificationAnswerRecord,
  toSelectedMultiChoiceIndicesRecord,
  toSelectedChoiceIndexRecord,
} from "./quiz";

describe("quiz helpers", () => {
  it("restores correctIndex from legacy answer text when needed", () => {
    expect(
      resolveQuizCorrectIndex({
        question: "What controls the cell?",
        choices: ["Nucleus", "Cytoplasm", "Membrane", "Ribosome"],
        correctIndex: -1,
        answer: "Nucleus",
        explanation: "The nucleus controls cell activity.",
      }),
    ).toBe(0);
  });

  it("accepts legacy answerIndex-style payloads", () => {
    expect(
      resolveQuizCorrectIndex({
        question: "What controls the cell?",
        choices: ["Nucleus", "Cytoplasm", "Membrane", "Ribosome"],
        correctIndex: -1,
        answerIndex: 0,
        explanation: "The nucleus controls cell activity.",
      }),
    ).toBe(0);
  });

  it("strips hardcoded choice labels before rendering displayed choices", () => {
    const displayedChoices = getDisplayedQuizChoices({
      question: "Which OOP principle hides implementation details?",
      choices: ["A. Encapsulation", "B) Abstraction", "C. Inheritance", "D) Polymorphism"],
      correctIndex: 0,
      explanation: "Encapsulation hides implementation details.",
    });

    expect(displayedChoices.map((choice) => choice.text)).toEqual(expect.arrayContaining([
      "Encapsulation",
      "Abstraction",
      "Inheritance",
      "Polymorphism",
    ]));
    expect(displayedChoices.some((choice) => /^[A-D][.)]/.test(choice.text))).toBe(false);
  });

  it("resolves legacy letter answers against sanitized choices", () => {
    expect(
      resolveQuizCorrectIndex({
        question: "Which OOP principle hides implementation details?",
        choices: ["A. Encapsulation", "B) Abstraction", "C. Inheritance", "D) Polymorphism"],
        correctIndex: -1,
        answer: "A",
        explanation: "Encapsulation hides implementation details.",
      }),
    ).toBe(0);
  });

  it("normalizes legacy string session selections into canonical choice indexes", () => {
    const quiz = [
      {
        question: "What controls the cell?",
        choices: ["Nucleus", "Cytoplasm", "Membrane", "Ribosome"],
        correctIndex: 0,
        explanation: "The nucleus controls cell activity.",
      },
    ];

    expect(toSelectedChoiceIndexRecord({ 0: "Membrane" }, quiz)).toEqual({ 0: 2 });
    expect(serializeSelectedChoiceIndexRecord({ 0: 2 })).toEqual({ 0: 2 });
  });

  it("normalizes legacy prefixed session selections into canonical choice indexes", () => {
    const quiz = [
      {
        question: "Which OOP principle hides implementation details?",
        choices: ["A. Encapsulation", "B) Abstraction", "C. Inheritance", "D) Polymorphism"],
        correctIndex: 0,
        explanation: "Encapsulation hides implementation details.",
      },
    ];

    expect(toSelectedChoiceIndexRecord({ 0: "A. Encapsulation" }, quiz)).toEqual({ 0: 0 });
    expect(toSelectedChoiceIndexRecord({ 0: "A" }, quiz)).toEqual({ 0: 0 });
    expect(toSelectedChoiceIndexRecord({ 0: "A)" }, quiz)).toEqual({ 0: 0 });
  });

  it("keeps displayed choice order deterministic for a question", () => {
    const quizItem = {
      question: "What is the derivative of sin(x)?",
      choices: ["cos(x)", "-cos(x)", "-sin(x)", "tan(x)"],
      correctIndex: 0,
      explanation: "The derivative of sin(x) is cos(x).",
    };

    expect(getDisplayedQuizChoices(quizItem)).toEqual(getDisplayedQuizChoices(quizItem));
  });

  it("keeps True/False choices in original order", () => {
    const displayedChoices = getDisplayedQuizChoices({
      question: "Ohm's Law states that voltage is directly proportional to current.",
      choices: ["True", "False"],
      correctIndex: 0,
      questionFormat: "TRUE_FALSE",
      explanation: "Ohm's Law relates voltage, current, and resistance.",
    });

    expect(displayedChoices).toEqual([
      { displayIndex: 0, canonicalIndex: 0, label: "A", text: "True" },
      { displayIndex: 1, canonicalIndex: 1, label: "B", text: "False" },
    ]);
  });

  it("resolves multi-select fallback correct index from correctIndices", () => {
    const item = {
      question: "Which properties describe acids?",
      choices: ["Donate protons", "Taste bitter", "Turn blue litmus red", "Release hydroxide ions"],
      correctIndex: -1,
      correctIndices: [0, 2],
      questionFormat: "MULTI_SELECT" as const,
      explanation: "Acids donate protons and turn blue litmus red.",
    };

    expect(resolveQuizCorrectIndex(item)).toBe(0);
    expect(resolveMultiSelectCorrectIndices(item)).toEqual([0, 2]);
  });

  it("checks multi-select answers as all-or-nothing exact sets", () => {
    const item = {
      question: "Which properties describe acids?",
      choices: ["Donate protons", "Taste bitter", "Turn blue litmus red", "Release hydroxide ions"],
      correctIndex: 0,
      correctIndices: [0, 2],
      questionFormat: "MULTI_SELECT" as const,
      explanation: "Acids donate protons and turn blue litmus red.",
    };

    expect(isMultiSelectSelectionCorrect(item, [2, 0])).toBe(true);
    expect(isMultiSelectSelectionCorrect(item, [0, 1, 2])).toBe(false);
    expect(isMultiSelectSelectionCorrect(item, [0])).toBe(false);
    expect(isMultiSelectSelectionCorrect(item, [])).toBe(false);
  });

  it("normalizes multi-select session selections into canonical choice index arrays", () => {
    const quiz = [
      {
        question: "Which properties describe acids?",
        choices: ["A. Donate protons", "B) Taste bitter", "C. Turn blue litmus red", "D) Release hydroxide ions"],
        correctIndex: 0,
        correctIndices: [0, 2],
        questionFormat: "MULTI_SELECT" as const,
        explanation: "Acids donate protons and turn blue litmus red.",
      },
    ];

    expect(toSelectedMultiChoiceIndicesRecord({ 0: ["C. Turn blue litmus red", "A"] }, quiz)).toEqual({ 0: [0, 2] });
  });

  it("scores identification answers using normalized accepted answers", () => {
    const item = {
      question: "Identify the law that relates voltage, current, and resistance.",
      choices: [],
      correctIndex: null,
      questionFormat: "IDENTIFICATION" as const,
      acceptableAnswers: ["Ohm's Law", "Ohms law"],
      explanation: "Ohm's Law relates voltage, current, and resistance.",
    };

    expect(resolveIdentificationAcceptedAnswers(item)).toEqual(["Ohm's Law", "Ohms law"]);
    expect(resolveQuizCorrectAnswer(item)).toBe("Ohm's Law");
    expect(isIdentificationAnswerCorrect(item, "  OHM'S   LAW ")).toBe(true);
    expect(isIdentificationAnswerCorrect(item, "Kirchhoff's Law")).toBe(false);
    expect(isIdentificationAnswerCorrect(item, "   ")).toBe(false);
  });

  it("normalizes identification session answers into string records", () => {
    const quiz = [
      {
        question: "Identify the law that relates voltage, current, and resistance.",
        choices: [],
        correctIndex: null,
        questionFormat: "IDENTIFICATION" as const,
        acceptableAnswers: ["Ohm's Law", "Ohms law"],
        explanation: "Ohm's Law relates voltage, current, and resistance.",
      },
    ];

    expect(toSelectedIdentificationAnswerRecord({ 0: "  Ohm's Law " }, quiz)).toEqual({ 0: "Ohm's Law" });
    expect(serializeSelectedIdentificationAnswerRecord({ 0: "  Ohm's Law ", 1: " " })).toEqual({ 0: "Ohm's Law" });
  });

  it("scores enumeration answers via exhaustive bipartite matching, not first-match greedy", () => {
    const item = {
      question: "Name the two example items.",
      choices: [],
      correctIndex: null,
      questionFormat: "ENUMERATION" as const,
      acceptableAnswerGroups: [["x", "y"], ["x"]],
      explanation: "Explanation",
    };

    expect(resolveEnumerationAcceptedAnswerGroups(item)).toEqual([["x", "y"], ["x"]]);
    expect(isEnumerationAnswerCorrect(item, ["x", "y"])).toBe(true);
  });

  it("scores fully correct enumeration answers case and whitespace insensitively", () => {
    const item = {
      question: "Name the three branches of government.",
      choices: [],
      correctIndex: null,
      questionFormat: "ENUMERATION" as const,
      acceptableAnswerGroups: [["Legislative", "Legislature"], ["Executive"], ["Judicial", "Judiciary"]],
      explanation: "Explanation",
    };

    expect(resolveQuizCorrectAnswer(item)).toBe("Legislative, Executive, Judicial");
    expect(isEnumerationAnswerCorrect(item, ["  EXECUTIVE ", "judiciary", "legislature"])).toBe(true);
    expect(isEnumerationAnswerCorrect(item, ["Legislative", "Executive", "Wrong Answer"])).toBe(false);
    expect(isEnumerationAnswerCorrect(item, ["Legislative", "", "Judicial"])).toBe(false);
  });

  it("normalizes enumeration session answers into array records preserving blank slots", () => {
    const quiz = [
      {
        question: "Name the three branches of government.",
        choices: [],
        correctIndex: null,
        questionFormat: "ENUMERATION" as const,
        acceptableAnswerGroups: [["Legislative"], ["Executive"], ["Judicial"]],
        explanation: "Explanation",
      },
    ];

    expect(toSelectedEnumerationAnswersRecord({ 0: ["Legislative", "", "Judicial"] }, quiz))
      .toEqual({ 0: ["Legislative", "", "Judicial"] });
    expect(serializeSelectedEnumerationAnswersRecord({ 0: ["Legislative", "", "Judicial"] }))
      .toEqual({ 0: ["Legislative", "", "Judicial"] });
  });

  it("groups only consecutive matching items with the same question group", () => {
    const sharedChoices = ["Bernoulli", "Pascal", "Archimedes", "Continuity"];
    const quiz = [
      {
        question: "Pressure in a confined fluid.",
        choices: sharedChoices,
        correctIndex: 1,
        questionFormat: "MATCHING" as const,
        questionGroup: "group-1",
        explanation: "Pascal's Law applies.",
      },
      {
        question: "Buoyant force equals displaced fluid weight.",
        choices: sharedChoices,
        correctIndex: 2,
        questionFormat: "MATCHING" as const,
        questionGroup: "group-1",
        explanation: "Archimedes' Principle applies.",
      },
      {
        question: "Standalone recall.",
        choices: ["A", "B", "C", "D"],
        correctIndex: 0,
        explanation: "A is correct.",
      },
      {
        question: "Same group but separated.",
        choices: sharedChoices,
        correctIndex: 0,
        questionFormat: "MATCHING" as const,
        questionGroup: "group-1",
        explanation: "Not grouped when separated.",
      },
    ];

    const grouped = groupQuizItems(quiz);

    expect(grouped).toHaveLength(3);
    expect(Array.isArray(grouped[0])).toBe(true);
    expect(grouped[0]).toHaveLength(2);
    expect(Array.isArray(grouped[1])).toBe(false);
    expect(Array.isArray(grouped[2])).toBe(false);
  });

  it("keeps standard MCQ deterministic shuffle unchanged", () => {
    const displayedChoices = getDisplayedQuizChoices({
      question: "What is the derivative of sin(x)?",
      choices: ["cos(x)", "-cos(x)", "-sin(x)", "tan(x)"],
      correctIndex: 0,
      explanation: "The derivative of sin(x) is cos(x).",
    });

    expect(displayedChoices.map((choice) => choice.canonicalIndex)).toEqual([0, 2, 3, 1]);
    expect(displayedChoices.map((choice) => choice.text)).toEqual(["cos(x)", "-sin(x)", "tan(x)", "-cos(x)"]);
  });

  it("sanitizes choice text without changing non-prefixed answers", () => {
    expect(sanitizeQuizChoiceText("A. Encapsulation")).toBe("Encapsulation");
    expect(sanitizeQuizChoiceText("B) Abstraction")).toBe("Abstraction");
    expect(sanitizeQuizChoiceText("Cost Accounting")).toBe("Cost Accounting");
  });

  it("removes bare letters from stored choices without changing their order or the answer", () => {
    const item = {
      question: "Which structure is last in, first out?",
      choices: ["A Stack", "B Queue", "C Heap", "D - Graph"],
      correctIndex: 0,
      explanation: "A stack removes the newest item first.",
    };
    const displayed = getDisplayedQuizChoices(item);

    expect(displayed.map((choice) => choice.text).sort()).toEqual(["Graph", "Heap", "Queue", "Stack"]);
    expect(displayed.map((choice) => choice.label)).toEqual(["A", "B", "C", "D"]);
    expect(displayed.find((choice) => choice.canonicalIndex === 0)?.text).toBe("Stack");
    expect(sanitizeQuizChoiceTexts(["A -5 V", "B 10 V", "C 15 V", "D 20 V"])).toEqual(["-5 V", "10 V", "15 V", "20 V"]);
  });

  it("removes only one label per choice", () => {
    expect(sanitizeQuizChoiceTexts(["A D.C. generator", "B A.C. motor", "C Alternator", "D Transformer"]))
      .toEqual(["D.C. generator", "A.C. motor", "Alternator", "Transformer"]);
    expect(sanitizeQuizChoiceTexts(["A. Encapsulation", "B) Abstraction", "C. Inheritance", "D) Polymorphism"]))
      .toEqual(["Encapsulation", "Abstraction", "Inheritance", "Polymorphism"]);
  });

  it.each([
    [["D.C. generator", "A.C. motor", "Alternator", "Transformer"]],
    [["A to F", "B to D", "C to E", "D to F"]],
    [["A heat detector", "A smoke detector", "A sprinkler", "A hose reel"]],
    [["A heat detector", "Sprinkler", "Hose", "Exit"]],
    [["B Stack", "A Queue", "C Heap", "D Graph"]],
    [["A Only", "B Only", "C Only", "D Only"]],
    [["A and B", "B and C", "C and D", "D and A"]],
    [["A = 5", "B = 5", "C = 6", "D = 7"]],
    [["A", "B", "C", "D"]],
  ])("keeps letters that belong to the choice: %j", (choices) => {
    expect(sanitizeQuizChoiceTexts(choices)).toEqual(choices);
  });
});
