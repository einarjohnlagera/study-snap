package com.studysnap.backend.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class QuizValidationUtilsTest {
    @org.junit.jupiter.api.Test
    void statementPairGuardClassifiesVerdictsChoicesAndScope() {
        String stem = "Statement I: One is true.\nStatement II: Two is false.\nWhich is correct?";
        java.util.List<String> choices = java.util.List.of(
                "D. Neither statement is correct", "B) Only Statement II is correct",
                "A: Both statements are correct", "C. Only Statement I is correct");
        assertThat(QuizValidationUtils.checkStatementPair(stem, choices, 3, "MCQ", true, false))
                .isEqualTo(QuizValidationUtils.StatementPairResult.OK);
        assertThat(QuizValidationUtils.checkStatementPair(stem, choices, 0, "MCQ", true, false))
                .isEqualTo(QuizValidationUtils.StatementPairResult.KEY_MISMATCH);
        assertThat(QuizValidationUtils.checkStatementPair(stem, choices, 3, "MCQ", null, false))
                .isEqualTo(QuizValidationUtils.StatementPairResult.MISSING_VERDICTS);
        assertThat(QuizValidationUtils.checkStatementPair("Ordinary question", choices, 3, "MCQ", true, false))
                .isEqualTo(QuizValidationUtils.StatementPairResult.NOT_STATEMENT_PAIR);
        assertThat(QuizValidationUtils.checkStatementPair(stem, choices, 3, "TRUE_FALSE", true, false))
                .isEqualTo(QuizValidationUtils.StatementPairResult.UNCLASSIFIED_CHOICES);
        assertThat(QuizValidationUtils.checkStatementPair(stem,
                java.util.List.of("Both", "Only Statement 1 is incorrect", "Only Statement 2", "Neither"),
                1, "MCQ", true, false)).isEqualTo(QuizValidationUtils.StatementPairResult.UNCLASSIFIED_CHOICES);
        assertThat(QuizValidationUtils.checkStatementPair(stem,
                java.util.List.of("Both", "Only Statement 11", "Only Statement 2", "Neither"),
                1, "MCQ", true, false)).isEqualTo(QuizValidationUtils.StatementPairResult.UNCLASSIFIED_CHOICES);
        assertThat(QuizValidationUtils.checkStatementPair(stem,
                java.util.List.of("Both", "Only Statement 1", "Only Statement I", "Neither"),
                1, "MCQ", true, false)).isEqualTo(QuizValidationUtils.StatementPairResult.UNCLASSIFIED_CHOICES);
    }


    @Test
    void hasInvalidChoices_detectsExactDuplicatesAndExtraWhitespace() {
        assertThat(QuizValidationUtils.hasInvalidChoices(List.of("A", "A", "B", "C"), null)).isTrue();
        assertThat(QuizValidationUtils.hasInvalidChoices(List.of("Derivative", "Derivative ", "Integral", "Limit"), null)).isTrue();
    }

    @Test
    void hasInvalidChoices_detectsDuplicatesAfterStrippingChoiceLabels() {
        assertThat(QuizValidationUtils.hasInvalidChoices(List.of(
                "A. Encapsulation",
                "Encapsulation",
                "B) Abstraction",
                "Polymorphism"
        ), null)).isTrue();
    }

    @Test
    void sanitizeChoiceTexts_stripsLeadingChoiceLabels() {
        assertThat(QuizValidationUtils.sanitizeChoiceTexts(List.of(
                "A. Encapsulation",
                "B) Abstraction",
                "c. Polymorphism",
                "D) Inheritance"
        ))).containsExactly("Encapsulation", "Abstraction", "Polymorphism", "Inheritance");
    }

    @Test
    void sanitizeChoiceTexts_stripsBareLettersWhenAllFourChoicesCarryThemInOrder() {
        assertThat(QuizValidationUtils.sanitizeChoiceTexts(List.of("A Stack", "B Queue", "C Heap", "D Graph")))
                .containsExactly("Stack", "Queue", "Heap", "Graph");
        assertThat(QuizValidationUtils.sanitizeChoiceTexts(List.of("A - Stack", "B - Queue", "C - Heap", "D - Graph")))
                .containsExactly("Stack", "Queue", "Heap", "Graph");
        assertThat(QuizValidationUtils.sanitizeChoiceTexts(List.of("A smoke alarm", "B Sprinkler", "C Hose", "D Exit")))
                .containsExactly("smoke alarm", "Sprinkler", "Hose", "Exit");
        assertThat(QuizValidationUtils.sanitizeChoiceTexts(List.of("A -5 V", "B 10 V", "C 15 V", "D 20 V")))
                .containsExactly("-5 V", "10 V", "15 V", "20 V");
    }

    @Test
    void sanitizeChoiceTexts_removesOnlyOneLabelPerChoice() {
        assertThat(QuizValidationUtils.sanitizeChoiceTexts(
                List.of("A D.C. generator", "B A.C. motor", "C Alternator", "D Transformer")))
                .containsExactly("D.C. generator", "A.C. motor", "Alternator", "Transformer");
        assertThat(QuizValidationUtils.sanitizeChoiceTexts(List.of("A: Jetty", "B: Pier", "C: Wharf", "D: Quay wall")))
                .containsExactly("Jetty", "Pier", "Wharf", "Quay wall");
    }

    @Test
    void sanitizeChoiceTexts_keepsLettersThatBelongToTheChoice() {
        List<List<String>> untouched = List.of(
                List.of("A heat detector", "A smoke detector", "A sprinkler", "A hose reel"),
                List.of("A heat detector", "Sprinkler", "Hose", "Exit"),
                List.of("B Stack", "A Queue", "C Heap", "D Graph"),
                List.of("A only", "B only", "C only", "D only"),
                List.of("A Only", "B Only", "C Only", "D Only"),
                List.of("A and B", "B and C", "C and D", "D and A"),
                List.of("A = 5", "B = 5", "C = 6", "D = 7"),
                List.of("A to F", "B to D", "C to E", "D to F"),
                List.of("A", "B", "C", "D")
        );
        for (List<String> choices : untouched) {
            assertThat(QuizValidationUtils.sanitizeChoiceTexts(choices)).isEqualTo(choices);
        }
    }

    @Test
    void hasInvalidChoices_treatsDistinctMathExpressionsAsUnique() {
        assertThat(QuizValidationUtils.hasInvalidChoices(List.of(
                "u'v + uv'",
                "u'v - uv'",
                "(u/v)^2",
                "uv' - u'v"
        ), null)).isFalse();
    }

    @Test
    void hasInvalidChoices_detectsBlankChoicesAndWrongChoiceCount() {
        assertThat(QuizValidationUtils.hasInvalidChoices(List.of("A", "", "C", "D"), null)).isTrue();
        assertThat(QuizValidationUtils.hasInvalidChoices(List.of("A", "B", "C"), null)).isTrue();
        assertThat(QuizValidationUtils.hasInvalidChoices(List.of("A", "B", "C", "D"), null)).isFalse();
    }

    @Test
    void hasInvalidChoices_allowsTwoChoiceTrueFalseOnlyWhenMarked() {
        assertThat(QuizValidationUtils.hasInvalidChoices(List.of("True", "False"), "TRUE_FALSE")).isFalse();
        assertThat(QuizValidationUtils.hasInvalidChoices(List.of("True", "False"), null)).isTrue();
        assertThat(QuizValidationUtils.hasInvalidChoices(List.of("True", "False", "Maybe"), "TRUE_FALSE")).isTrue();
        assertThat(QuizValidationUtils.hasInvalidChoices(List.of("True", "True"), "TRUE_FALSE")).isTrue();
    }

    // An IDENTIFICATION answer is graded by exact normalized string equality, so a stem asking for the
    // notation ITSELF cannot be graded fairly -- x^2 + y^2, x² + y² and y² + x² are all correct and none
    // match as text. This is the exact question that shipped and marked the correct answer wrong.
    @Test
    void isFormatStemMismatch_rejectsIdentificationAskingForAnAlgebraicExpression() {
        assertThat(QuizValidationUtils.isFormatStemMismatch(
                "Identify the algebraic expression for the sum of the squares of two variables $x$ and $y$.",
                List.of(),
                "IDENTIFICATION"
        )).isTrue();
    }

    // The rule is about the ANSWER'S FORM, not the subject -- it must cover every subject NoteLib serves.
    @Test
    void isFormatStemMismatch_rejectsIdentificationAskingForNotationInAnySubject() {
        assertThat(QuizValidationUtils.isFormatStemMismatch(
                "Identify the chemical formula for water.", List.of(), "IDENTIFICATION"
        )).isTrue();
        assertThat(QuizValidationUtils.isFormatStemMismatch(
                "Write the equation for Newton's Second Law.", List.of(), "IDENTIFICATION"
        )).isTrue();
        assertThat(QuizValidationUtils.isFormatStemMismatch(
                "State the mathematical expression for kinetic energy.", List.of(), "IDENTIFICATION"
        )).isTrue();
    }

    // False-positive guard. A formula's NAME is a perfectly valid IDENTIFICATION answer -- only the
    // notation itself is not. Over-rejecting would silently delete a legitimate question format.
    @Test
    void isFormatStemMismatch_allowsIdentificationAskingForANameOrTerm() {
        assertThat(QuizValidationUtils.isFormatStemMismatch(
                "Which law states that force equals mass times acceleration?", List.of(), "IDENTIFICATION"
        )).isFalse();
        assertThat(QuizValidationUtils.isFormatStemMismatch(
                "Identify the organelle that produces ATP.", List.of(), "IDENTIFICATION"
        )).isFalse();
        assertThat(QuizValidationUtils.isFormatStemMismatch(
                "Name the process by which plants convert light into chemical energy.", List.of(), "IDENTIFICATION"
        )).isFalse();
    }

    // The IDENTIFICATION branch must not change how other formats are judged.
    @Test
    void isFormatStemMismatch_leavesNonIdentificationFormatsUnchanged() {
        assertThat(QuizValidationUtils.isFormatStemMismatch(
                "Identify the algebraic expression for the sum of the squares.",
                List.of("A", "B", "C", "D"),
                "MULTI_CHOICE"
        )).isFalse();
    }

    @Test
    void isFormatStemMismatch_detectsTrueFalseWhichIsCorrectStem() {
        assertThat(QuizValidationUtils.isFormatStemMismatch(
                "Which is correct about photosynthesis?",
                List.of("True", "False"),
                "TRUE_FALSE"
        )).isTrue();
    }

    @Test
    void isFormatStemMismatch_detectsWhichOfTheFollowingStem() {
        assertThat(QuizValidationUtils.isFormatStemMismatch(
                "Which of the following describes glycolysis?",
                List.of("True", "False"),
                "TRUE_FALSE"
        )).isTrue();
    }

    @Test
    void isFormatStemMismatch_detectsMultiStatementWhichIsCorrectStem() {
        assertThat(QuizValidationUtils.isFormatStemMismatch(
                "Statement 1: ATP stores usable energy. Statement 2: Oxygen is the final electron acceptor. Which is correct?",
                List.of("True", "False"),
                "TRUE_FALSE"
        )).isTrue();
    }

    @Test
    void isFormatStemMismatch_detectsAllExceptStem() {
        assertThat(QuizValidationUtils.isFormatStemMismatch(
                "All of the following are properties of enzymes except one.",
                List.of("True", "False"),
                "TRUE_FALSE"
        )).isTrue();
    }

    @Test
    void isFormatStemMismatch_detectsTrueFalseChoicesEvenWithoutFormat() {
        assertThat(QuizValidationUtils.isFormatStemMismatch(
                "Which statement best describes mitosis?",
                List.of("False", "True"),
                null
        )).isTrue();
    }

    @Test
    void isFormatStemMismatch_allowsLegitimateDeclarativeTrueFalse() {
        assertThat(QuizValidationUtils.isFormatStemMismatch(
                "Statement: Passive cooling reduces HVAC dependency. — True or False?",
                List.of("True", "False"),
                "TRUE_FALSE"
        )).isFalse();
    }

    @Test
    void isFormatStemMismatch_allowsNormalMcqAndOtherFormats() {
        assertThat(QuizValidationUtils.isFormatStemMismatch(
                "Which is correct about enzymes?",
                List.of("They lower activation energy", "They become reactants", "They remove products", "They stop reactions"),
                "MCQ"
        )).isFalse();
        assertThat(QuizValidationUtils.isFormatStemMismatch(
                "Which properties apply to enzymes?",
                List.of("Reusable", "Specific", "Lower activation energy", "Always consumed"),
                "MULTI_SELECT"
        )).isFalse();
        assertThat(QuizValidationUtils.isFormatStemMismatch(
                "Match the law to its description.",
                List.of("Ohm's Law", "Kirchhoff's Law", "Faraday's Law", "Lenz's Law"),
                "MATCHING"
        )).isFalse();
    }

    @Test
    void hasInvalidCorrectIndices_validatesMultiSelectCorrectIndexCountAndRange() {
        List<String> choices = List.of("A", "B", "C", "D");

        assertThat(QuizValidationUtils.hasInvalidCorrectIndices(List.of(0), choices, "MULTI_SELECT")).isTrue();
        assertThat(QuizValidationUtils.hasInvalidCorrectIndices(List.of(0, 2), choices, "MULTI_SELECT")).isFalse();
        assertThat(QuizValidationUtils.hasInvalidCorrectIndices(List.of(0, 1, 2), choices, "MULTI_SELECT")).isFalse();
        assertThat(QuizValidationUtils.hasInvalidCorrectIndices(List.of(0, 4), choices, "MULTI_SELECT")).isTrue();
        assertThat(QuizValidationUtils.hasInvalidCorrectIndices(List.of(0, 0), choices, "MULTI_SELECT")).isTrue();
        assertThat(QuizValidationUtils.hasInvalidCorrectIndices(null, choices, "MCQ")).isFalse();
    }

    @Test
    void answerExplanationConsistency_rejectsReportedIncidentAndAcceptsCorrectKey() {
        List<String> choices = List.of("15%", "30%", "25%", "10%");
        String explanation = "The increase is (15 / 50) × 100% = 30%.";

        assertThat(QuizValidationUtils.isAnswerExplanationInternallyInconsistent(
                choices, 2, "MCQ", explanation, null)).isTrue();
        assertThat(QuizValidationUtils.isAnswerExplanationInternallyInconsistent(
                choices, 1, "MCQ", explanation, null)).isFalse();
    }

    @Test
    void answerExplanationConsistency_toleratesLatexDelimiterMismatch() {
        assertThat(QuizValidationUtils.isAnswerExplanationInternallyInconsistent(
                List.of("15\\%", "30\\%", "25\\%", "10\\%"), 1, "MCQ",
                "The result is $30\\%$.", null)).isFalse();
    }

    @Test
    void answerExplanationConsistency_toleratesTextWrapperAndTildeSpacing() {
        assertThat(QuizValidationUtils.isAnswerExplanationInternallyInconsistent(
                List.of("5 mL", "10 \\text{ mL}", "15 mL", "20 mL"), 1, "MCQ",
                "The dose is 10 mL.", null)).isFalse();
        assertThat(QuizValidationUtils.isAnswerExplanationInternallyInconsistent(
                List.of("1732 N", "3464~N", "5196 N", "6928 N"), 1, "MCQ",
                "The force is 3464 N.", null)).isFalse();
    }

    @Test
    void answerExplanationConsistency_toleratesChoicePrecisionRounding() {
        assertThat(QuizValidationUtils.isAnswerExplanationInternallyInconsistent(
                List.of("₱10,000", "₱12,000", "₱13,393", "₱15,000"), 2, "MCQ",
                "The computed amount is ₱13,392.86.", null)).isFalse();
    }

    @Test
    void answerExplanationConsistency_usesNumericBoundariesForOverlappingChoices() {
        List<String> choices = List.of("5%", "25%", "35%", "45%");

        assertThat(QuizValidationUtils.isAnswerExplanationInternallyInconsistent(
                choices, 1, "MCQ", "The result is 25%.", null)).isFalse();
        assertThat(QuizValidationUtils.isAnswerExplanationInternallyInconsistent(
                choices, 0, "MCQ", "The result is 25%.", null)).isTrue();
    }

    @Test
    void answerExplanationConsistency_distinguishesNegativeChoiceFromItsPositiveSubstring() {
        // Found by a scoped Opus falsification pass at the v0.162.0 signoff: "0.40" as a literal substring
        // is invisible to a leading sign, so it used to match inside "-0.40" and mask a real mismatch.
        List<String> choices = List.of("0.60", "0.40", "0.20", "-0.40");

        // Keyed 0.40, but the explanation actually states the negated distractor -0.40: this MUST be
        // caught (the correct value is genuinely absent; a different choice's value is present).
        assertThat(QuizValidationUtils.isAnswerExplanationInternallyInconsistent(
                choices, 1, "MCQ", "The computed value is -0.40.", null)).isTrue();

        // Keyed -0.40, explanation states the positive distractor 0.40: same defect from the other
        // direction, also must be caught.
        assertThat(QuizValidationUtils.isAnswerExplanationInternallyInconsistent(
                choices, 3, "MCQ", "The computed value is 0.40.", null)).isTrue();

        // Keyed 0.40, explanation correctly states 0.40 (no sign): must NOT be flagged.
        assertThat(QuizValidationUtils.isAnswerExplanationInternallyInconsistent(
                choices, 1, "MCQ", "The computed value is 0.40.", null)).isFalse();

        // Keyed -0.40, explanation correctly states -0.40: must NOT be flagged.
        assertThat(QuizValidationUtils.isAnswerExplanationInternallyInconsistent(
                choices, 3, "MCQ", "The computed value is -0.40.", null)).isFalse();
    }

    @Test
    void answerExplanationConsistency_acceptsKeyWhenExplanationAlsoMentionsDistractor() {
        assertThat(QuizValidationUtils.isAnswerExplanationInternallyInconsistent(
                List.of("23%", "30%", "15%", "50%"), 1, "MCQ",
                "A common error is 15/65 ≈ 23%, but the correct base gives 30%.", null)).isFalse();
    }

    @Test
    void answerExplanationConsistency_skipsProseChoicesAndNonMcqFormats() {
        assertThat(QuizValidationUtils.isAnswerExplanationInternallyInconsistent(
                List.of("Faster", "Slower", "Unchanged", "Unknown"), 0, "MCQ",
                "The explanation names Slower.", null)).isFalse();

        for (String format : List.of(
                "TRUE_FALSE", "MULTI_SELECT", "MATCHING", "IDENTIFICATION", "ENUMERATION")) {
            assertThat(QuizValidationUtils.isAnswerExplanationInternallyInconsistent(
                    List.of("10%", "20%", "30%", "40%"), 0, format,
                    "The result is 20%.", null)).as(format).isFalse();
        }
    }

    @Test
    void buildFallbackExplanation_returnsExpectedText() {
        assertThat(QuizValidationUtils.buildFallbackExplanation(null))
                .isEqualTo("Review this question in your notes.");
        assertThat(QuizValidationUtils.buildFallbackExplanation("   "))
                .isEqualTo("Review this question in your notes.");
        assertThat(QuizValidationUtils.buildFallbackExplanation("Photosynthesis"))
                .isEqualTo("Review the Photosynthesis concept in your notes.");
    }
}
