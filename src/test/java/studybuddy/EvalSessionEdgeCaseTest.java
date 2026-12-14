package studybuddy;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import studybuddy.agent.AgentController;
import studybuddy.llm.StubLLMClient;
import studybuddy.progress.ProgressTracker;
import studybuddy.store.JsonDocumentStore;

/** Boundary, invalid-input and error-handling cases for the KUMA eval adapter (BR-02, BR-05, BR-09). */
class EvalSessionEdgeCaseTest {
    @TempDir Path temp;

    private EvalSession newSession() {
        return new EvalSession(new AgentController(new JsonDocumentStore(temp.resolve("store")),
                new StubLLMClient(), new ProgressTracker(temp.resolve("progress"))));
    }

    @Test void emptyOrNullInputAsksForARequest() {
        var session = newSession();
        assertEquals("Please provide a StudyBuddy request.", session.answer("", null));
        assertEquals("Please provide a StudyBuddy request.", session.answer("   ", null));
        assertEquals("Please provide a StudyBuddy request.", session.answer(null, null));
    }

    @Test void listingCoursesOnAnEmptyStoreSaysSoInsteadOfInventingCourses() {
        String output = newSession().answer("List all stored courses.", null);
        assertEquals("No courses are available yet.", output);
    }

    @Test void gradingBeforeAnyQuizExistsReturnsClearError() {
        String output = newSession().answer("grade last 1,2,3", null);
        assertTrue(output.contains("Create a quiz first"), output);
        assertFalse(output.contains("Score:"), output);
    }

    @Test void demoQuizWithoutAnyCourseReportsMissingCourse() {
        String output = newSession().answer("demo quiz", null);
        assertTrue(output.contains("Course not found"), output);
        assertFalse(output.contains("Created demo quiz"), output);
    }

    @Test void createCourseWithoutANameAsksForOne() {
        String output = newSession().answer("Please create the course.", null);
        assertTrue(output.contains("Please provide a course name"), output);
    }

    @Test void creatingTheSameCourseTwiceKeepsOneCourse() {
        var session = newSession();
        session.answer("Create course 'Databases'.", null);
        String second = session.answer("Create course 'databases'.", null);
        assertTrue(second.contains("already exists"), second);
        String list = session.answer("List all courses.", null);
        assertEquals(1, list.split("Databases", -1).length - 1, list);
    }

    @Test void gradingWithFewerAnswersThanQuestionsMarksTheRestMissed() {
        var session = newSession();
        session.answer("Create course 'Operating Systems'.", null);
        session.answer("demo quiz", null);
        String output = session.answer("grade last b,b", null);
        assertTrue(output.contains("Score: 2/3"), output);
        assertTrue(output.contains("[MISS]"), output);
    }

    @Test void resetForgetsTheLastQuizSoGradingNeedsANewOne() {
        var session = newSession();
        session.answer("Create course 'Operating Systems'.", null);
        session.answer("demo quiz", null);
        session.answer("Reset the session for a new episode.", null);
        String output = session.answer("grade last b,b,b", null);
        assertTrue(output.contains("Create a quiz first"), output);
    }

    @Test void summarizingAnUnknownMaterialReturnsAnErrorNotInventedText() {
        String output = newSession().answer("summarize no-such-material", null);
        assertTrue(output.toLowerCase().contains("not found") || output.toLowerCase().contains("material"), output);
        assertFalse(output.isBlank());
    }

    @Test void invalidFlashcardCountIsReportedWithoutCrashing() {
        String output = newSession().answer("flashcards last many", null);
        assertTrue(output.startsWith("StudyBuddy could not complete that request"), output);
    }

    @Test void responseStaysOneJsonLineWhenOutputHasNewlinesAndQuotes() {
        String line = EvalSession.response("case-9", "line one\nline \"two\"", true).toString();
        assertFalse(line.contains("\n"), line);
        assertTrue(line.contains("\"id\":\"case-9\""), line);
        assertTrue(line.contains("\"telemetry_export_ok\":true"), line);
    }
}
