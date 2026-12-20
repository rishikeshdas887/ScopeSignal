package com.scopesignal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.scopesignal.model.AnswerType;
import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.Evidence;
import com.scopesignal.model.Priority;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.RequirementCategory;
import com.scopesignal.model.RequirementStatus;
import com.scopesignal.model.ResponseAnswer;
import com.scopesignal.model.ResponseAnswerState;
import com.scopesignal.model.ReviewState;
import com.scopesignal.model.SourceType;
import com.scopesignal.web.dto.ResponseAnswerInput;

class ResponseReconcilerTest {

    private final ResponseReconciler reconciler = new ResponseReconciler();

    private static ClarificationQuestion question(String id, String text, AnswerType type,
                                                  List<String> options, boolean allowOther, String... related) {
        return new ClarificationQuestion(id, text, "why", Priority.HIGH, "because it blocks planning", type,
                options, allowOther, true, List.of(related), true, "AI", 0);
    }

    private static Requirement confirmed(String id, RequirementCategory category, String text, String quote) {
        return new Requirement(id, category, text, RequirementStatus.CONFIRMED,
                new Evidence(quote, SourceType.ORIGINAL_REQUEST, "original", true, "verified"),
                ReviewState.ACCEPTED, "", null, List.of());
    }

    @Test
    void numberedAnswersMapToQuestionOrderAndMissingNumbersAreUnanswered() {
        List<ClarificationQuestion> questions = List.of(
                question("q-1", "What is the target delivery date?", AnswerType.DATE, List.of(), false),
                question("q-2", "Which features must the project include?", AnswerType.FREE_TEXT, List.of(), false),
                question("q-3", "Can you approve the homepage design first?", AnswerType.YES_NO, List.of(), false));
        String raw = "Hi, here are our answers.\n\n"
                + "1. The launch date is 15 March 2027.\n"
                + "2. We need a booking form for clients to reserve a call.\n";

        List<ResponseAnswer> answers = reconciler.reconcile(raw, questions, List.of(), 1);

        assertThat(answers).hasSize(3);
        ResponseAnswer first = answers.get(0);
        assertThat(first.id()).isEqualTo("a-1-1");
        assertThat(first.questionId()).isEqualTo("q-1");
        assertThat(first.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(first.suggestedState()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(first.answerText()).isEqualTo("The launch date is 15 March 2027.");
        assertThat(raw).contains(first.answerText());
        assertThat(first.interpretation()).isEqualTo("Client answered: The launch date is 15 March 2027.");
        assertThat(first.appliedRequirementId()).isNull();

        assertThat(answers.get(1).state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(answers.get(1).answerText()).isEqualTo("We need a booking form for clients to reserve a call.");

        ResponseAnswer third = answers.get(2);
        assertThat(third.state()).isEqualTo(ResponseAnswerState.UNANSWERED);
        assertThat(third.answerText()).isEmpty();
        assertThat(third.interpretation()).contains("No answer");
        assertThat(third.note()).contains("No answer was found");
    }

    @Test
    void plainParagraphsWithoutNumberingAreRejectedNotGuessed() {
        List<ClarificationQuestion> questions = List.of(
                question("q-1", "What is the target delivery date?", AnswerType.DATE, List.of(), false),
                question("q-2", "What does 'modern' mean for this project?", AnswerType.FREE_TEXT, List.of(), false));
        String raw = "The launch date is 15 March 2027.\n\nWe like it.\n";

        assertThatThrownBy(() -> reconciler.reconcile(raw, questions, List.of(), 1))
                .isInstanceOf(ResponseReconciler.MappingException.class)
                .satisfies(e -> {
                    ResponseReconciler.MappingException m = (ResponseReconciler.MappingException) e;
                    assertThat(m.field()).isEqualTo("responseText");
                    assertThat(m.getMessage()).contains("Could not match the answers to the questions with confidence");
                });
    }

    @Test
    void numberedListMustStartAtOneAndStayInRangeWithoutRepeats() {
        List<ClarificationQuestion> questions = List.of(
                question("q-1", "What is the target delivery date?", AnswerType.DATE, List.of(), false),
                question("q-2", "Which features must the project include?", AnswerType.FREE_TEXT, List.of(), false));

        for (String unsafe : new String[] {
                "2. 15 March 2027\n1. A booking form.",
                "1. 15 March 2027\n1. A booking form.",
                "1. 15 March 2027\n3. A booking form.",
                "Q2: 15 March 2027"}) {
            assertThatThrownBy(() -> reconciler.reconcile(unsafe, questions, List.of(), 1))
                    .isInstanceOf(ResponseReconciler.MappingException.class);
        }

        // A gap is safe: the skipped question stays unanswered.
        List<ResponseAnswer> gap = reconciler.reconcile("1. 15 March 2027", questions, List.of(), 1);
        assertThat(gap.get(0).answerText()).isEqualTo("15 March 2027");
        assertThat(gap.get(1).state()).isEqualTo(ResponseAnswerState.UNANSWERED);
    }

    @Test
    void explicitAnswersMapByQuestionIdAndIgnoreTextOrder() {
        List<ClarificationQuestion> questions = List.of(
                question("q-1", "What is the target delivery date?", AnswerType.DATE, List.of(), false),
                question("q-2", "Which features must the project include?", AnswerType.FREE_TEXT, List.of(), false),
                question("q-3", "Can you approve the homepage design first?", AnswerType.YES_NO, List.of(), false));
        String raw = "We need a booking form. The launch is 15 March 2027. Thanks.";
        List<ResponseAnswerInput> mapped = List.of(
                new ResponseAnswerInput("q-3", "15 March 2027"),
                new ResponseAnswerInput("q-1", "We need a booking form"));

        List<ResponseAnswer> answers = reconciler.reconcile(raw, questions, List.of(), 1, mapped);

        // Explicit mapping wins even when an answer sits under the wrong question in the text.
        assertThat(answers.get(0).answerText()).isEqualTo("We need a booking form");
        assertThat(answers.get(1).state()).isEqualTo(ResponseAnswerState.UNANSWERED);
        assertThat(answers.get(1).answerText()).isEmpty();
        assertThat(answers.get(2).answerText()).isEqualTo("15 March 2027");
    }

    @Test
    void explicitAnswersRejectUnknownDuplicateAndMissingText() {
        List<ClarificationQuestion> questions = List.of(
                question("q-1", "What is the target delivery date?", AnswerType.DATE, List.of(), false));
        String raw = "1. 15 March 2027";

        assertThatThrownBy(() -> reconciler.reconcile(raw, questions, List.of(), 1,
                List.of(new ResponseAnswerInput("q-9", "15 March 2027"))))
                .isInstanceOf(ResponseReconciler.MappingException.class)
                .satisfies(e -> assertThat(((ResponseReconciler.MappingException) e).field()).isEqualTo("answers"));
        assertThatThrownBy(() -> reconciler.reconcile(raw, questions, List.of(), 1,
                List.of(new ResponseAnswerInput("q-1", "15 March 2027"), new ResponseAnswerInput("q-1", "15 March 2027"))))
                .isInstanceOf(ResponseReconciler.MappingException.class);
        assertThatThrownBy(() -> reconciler.reconcile(raw, questions, List.of(), 1,
                List.of(new ResponseAnswerInput("q-1", "20 April 2027"))))
                .isInstanceOf(ResponseReconciler.MappingException.class)
                .satisfies(e -> assertThat(e.getMessage()).contains("must be copied from the client response text"));
    }

    @Test
    void notDecidedVagueAndHedgeAnswersAreNotFullyAnswered() {
        List<ClarificationQuestion> questions = List.of(
                question("q-1", "Which tasks will the developer handle?", AnswerType.FREE_TEXT, List.of(), false),
                question("q-2", "What is the budget range?", AnswerType.FREE_TEXT, List.of(), false),
                question("q-3", "What style do you want?", AnswerType.FREE_TEXT, List.of(), false));
        String raw = "1. We haven't decided yet.\n\n"
                + "2. Something modern and attractive.\n\n"
                + "3. Maybe a dark theme with large photos.";

        List<ResponseAnswer> answers = reconciler.reconcile(raw, questions, List.of(), 1);

        ResponseAnswer notDecided = answers.get(0);
        assertThat(notDecided.state()).isEqualTo(ResponseAnswerState.PARTIALLY_ANSWERED);
        assertThat(notDecided.note()).contains("not decided");
        assertThat(notDecided.interpretation()).startsWith("Partial answer:");

        ResponseAnswer vague = answers.get(1);
        assertThat(vague.state()).isEqualTo(ResponseAnswerState.AMBIGUOUS);
        assertThat(vague.note()).contains("\"modern\"").contains("\"attractive\"");
        assertThat(vague.interpretation()).startsWith("Unclear answer:");

        ResponseAnswer hedge = answers.get(2);
        assertThat(hedge.state()).isEqualTo(ResponseAnswerState.AMBIGUOUS);
        assertThat(hedge.note()).contains("vague or unsure");
    }

    @Test
    void answerWithDifferentNumbersThanTheLinkedConfirmedRequirementIsConflicting() {
        Requirement fivePages = confirmed("req-1", RequirementCategory.DELIVERABLE,
                "The website must contain five pages.", "five-page");
        List<ClarificationQuestion> questions = List.of(
                question("q-1", "How many pages will the site have?", AnswerType.FREE_TEXT, List.of(), false, "req-1"));

        ResponseAnswer conflict = reconciler.reconcile("1. We need 7 pages in total.", questions, List.of(fivePages), 1).get(0);
        assertThat(conflict.state()).isEqualTo(ResponseAnswerState.CONFLICTING);
        assertThat(conflict.note()).contains("req-1").contains("five pages");
        assertThat(conflict.interpretation()).startsWith("Conflicts with an earlier requirement.");

        ResponseAnswer wordConflict = reconciler.reconcile("1. Seven pages would be better.", questions, List.of(fivePages), 1).get(0);
        assertThat(wordConflict.state()).isEqualTo(ResponseAnswerState.CONFLICTING);

        ResponseAnswer agreed = reconciler.reconcile("1. Five pages is enough for now.", questions, List.of(fivePages), 1).get(0);
        assertThat(agreed.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
    }

    @Test
    void numericAnswerDoesNotConflictWithALinkedRequirementThatStatesNoNumbers() {
        // Real model output links a date question to a general objective like this one.
        Requirement objective = confirmed("req-1", RequirementCategory.OBJECTIVE,
                "Build a website for a small consulting business",
                "website built quickly for our small consulting business");
        List<ClarificationQuestion> questions = List.of(
                question("q-3", "What is the target delivery date?", AnswerType.DATE, List.of(), false, "req-1"));

        ResponseAnswer answer = reconciler.reconcile("1. 15 March 2027.", questions, List.of(objective), 1).get(0);

        assertThat(answer.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(answer.note()).contains("date");
    }

    @Test
    void choiceAnswersMatchOptionsEvenWhenAnOptionContainsAVagueWord() {
        List<String> options = List.of("Minimal and typography-led", "Bold colours and large imagery");
        List<ClarificationQuestion> strict = List.of(
                question("q-1", "What does 'modern' mean for this project?", AnswerType.SINGLE_CHOICE, options, false));

        ResponseAnswer matched = reconciler.reconcile("1. Minimal and typography-led, please.", strict, List.of(), 1).get(0);
        assertThat(matched.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(matched.note()).contains("matches the option");

        ResponseAnswer noMatch = reconciler.reconcile("1. Something with a red header.", strict, List.of(), 1).get(0);
        assertThat(noMatch.state()).isEqualTo(ResponseAnswerState.AMBIGUOUS);
        assertThat(noMatch.note()).contains("does not match any listed option");

        List<ClarificationQuestion> withOther = List.of(
                question("q-1", "What does 'modern' mean for this project?", AnswerType.SINGLE_CHOICE, options, true));
        ResponseAnswer other = reconciler.reconcile("1. Something with a red header.", withOther, List.of(), 1).get(0);
        assertThat(other.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(other.note()).contains("outside the listed options");
    }

    @Test
    void answerThatMatchesSeveralOptionsIsAmbiguousForSingleChoiceOnly() {
        List<ClarificationQuestion> single = List.of(
                question("q-1", "Do you need a live chat widget?", AnswerType.SINGLE_CHOICE,
                        List.of("Yes", "No"), false));
        ResponseAnswer both = reconciler.reconcile("1. Yes and no.", single, List.of(), 1).get(0);
        assertThat(both.state()).isEqualTo(ResponseAnswerState.AMBIGUOUS);
        assertThat(both.note()).contains("more than one listed option");

        List<ClarificationQuestion> multi = List.of(
                question("q-1", "Which widgets do you need?", AnswerType.MULTI_CHOICE,
                        List.of("Yes", "No"), false));
        ResponseAnswer selected = reconciler.reconcile("1. Yes and no.", multi, List.of(), 1).get(0);
        assertThat(selected.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(selected.note()).contains("matches the options: Yes, No");
    }

    @Test
    void yesNoAnswerThatMixesYesAndNoIsAmbiguous() {
        List<ClarificationQuestion> questions = List.of(
                question("q-1", "Can you approve the homepage design first?", AnswerType.YES_NO, List.of(), false));

        ResponseAnswer mixed = reconciler.reconcile("1. Yes and no.", questions, List.of(), 1).get(0);
        assertThat(mixed.state()).isEqualTo(ResponseAnswerState.AMBIGUOUS);
        assertThat(mixed.note()).contains("mixes yes and no");

        ResponseAnswer reversed = reconciler.reconcile("1. No, actually yes.", questions, List.of(), 1).get(0);
        assertThat(reversed.state()).isEqualTo(ResponseAnswerState.AMBIGUOUS);
    }

    @Test
    void shortOptionMatchesOnlyAsAWholeWord() {
        List<ClarificationQuestion> questions = List.of(
                question("q-1", "Do you want a live chat widget?", AnswerType.SINGLE_CHOICE,
                        List.of("Yes", "No"), false));

        ResponseAnswer notMatched = reconciler.reconcile("1. Not really, we prefer a bold header.", questions, List.of(), 1).get(0);
        assertThat(notMatched.state()).isEqualTo(ResponseAnswerState.AMBIGUOUS);
        assertThat(notMatched.note()).contains("does not match any listed option");

        ResponseAnswer matched = reconciler.reconcile("1. No, we do not need one.", questions, List.of(), 1).get(0);
        assertThat(matched.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(matched.note()).contains("matches the option: No");
    }

    @Test
    void answerTypeChecksRequireClearYesNoDateNumberOrLength() {
        List<ClarificationQuestion> questions = List.of(
                question("q-1", "Can you approve the homepage design first?", AnswerType.YES_NO, List.of(), false),
                question("q-2", "When should the site launch?", AnswerType.DATE, List.of(), false),
                question("q-3", "How many rounds of changes are included?", AnswerType.NUMBER, List.of(), false),
                question("q-4", "What must be true for you to accept the finished work?", AnswerType.FREE_TEXT, List.of(), false));

        List<ResponseAnswer> answers = reconciler.reconcile("1. Yes, that works for us.\n\n"
                + "2. It should be live by the end of summer.\n\n"
                + "3. Around twenty or thirty.\n\n"
                + "4. Looks good to me.", questions, List.of(), 1);
        assertThat(answers).extracting(ResponseAnswer::state)
                .containsOnly(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(answers.get(1).note()).contains("date");
        assertThat(answers.get(2).note()).contains("number");

        List<ResponseAnswer> partial = reconciler.reconcile("1. We will talk about it later.\n\n"
                + "2. Whenever it is ready.\n\n"
                + "3. A good amount.\n\n"
                + "4. Looks fine.", questions, List.of(), 1);
        assertThat(partial).extracting(ResponseAnswer::state)
                .containsOnly(ResponseAnswerState.PARTIALLY_ANSWERED);
        assertThat(partial.get(0).note()).contains("not a clear yes or no");
        assertThat(partial.get(1).note()).contains("clear date");
        assertThat(partial.get(2).note()).contains("does not give a number");
        assertThat(partial.get(3).note()).contains("short");
    }

    @Test
    void fillerAnswersAreUnanswered() {
        List<ClarificationQuestion> questions = List.of(
                question("q-1", "What is the deadline?", AnswerType.FREE_TEXT, List.of(), false),
                question("q-2", "Which pages do you need?", AnswerType.FREE_TEXT, List.of(), false),
                question("q-3", "Who supplies the images?", AnswerType.FREE_TEXT, List.of(), false));

        List<ResponseAnswer> answers = reconciler.reconcile("1. N/A\n2.\n3. -", questions, List.of(), 1);

        assertThat(answers).extracting(ResponseAnswer::state).containsOnly(ResponseAnswerState.UNANSWERED);
        assertThat(answers).allSatisfy(a -> assertThat(a.answerText()).isEmpty());
    }

    @Test
    void veryLongAnswerIsCutToAWordBoundaryAndStaysExactSourceText() {
        String raw = "1. We need a full booking system " + "with many details ".repeat(150);
        List<ClarificationQuestion> questions = List.of(
                question("q-1", "Which features must the project include?", AnswerType.FREE_TEXT, List.of(), false));

        ResponseAnswer answer = reconciler.reconcile(raw, questions, List.of(), 1).get(0);

        assertThat(answer.answerText().length()).isLessThanOrEqualTo(ResponseReconciler.MAX_ANSWER);
        assertThat(answer.answerText()).isNotBlank();
        assertThat(raw).contains(answer.answerText());
        assertThat(answer.state()).isEqualTo(ResponseAnswerState.FULLY_ANSWERED);
        assertThat(answer.interpretation().length()).isLessThanOrEqualTo(ResponseReconciler.MAX_INTERPRETATION);
    }
}
