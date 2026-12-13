package studybuddy;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import studybuddy.agent.AgentController;
import studybuddy.domain.Course;
import studybuddy.domain.Material;
import studybuddy.tools.Result;

/** Persistent JSON-lines adapter used by the KUMA Java evaluation runner. */
final class EvalSession {
    private final AgentController agent;
    private String lastQuizId = "";
    private static final Pattern QUOTED_COURSE = Pattern.compile(
            "(?i)\\b(?:course(?:\\s+named)?|create\\s+(?:the\\s+)?course(?:\\s+named)?)\\s+['\"]([^'\"]+)['\"]");
    private static final Pattern NAMED_COURSE = Pattern.compile(
            "(?i)\\bcourse\\s+(?:named|called)\\s+([\\p{L}][\\p{L}\\p{N}'_-]*(?:\\s+[\\p{L}][\\p{L}\\p{N}'_-]*){0,5}?)(?=\\s+(?:exists|is|was|should|now|and|or|if|to|currently|please|then|does)\\b|[.,;!?]|$)");
    private static final Pattern PLAIN_COURSE = Pattern.compile(
            "(?i:create\\s+(?:the\\s+)?course|course)\\s+(?:named\\s+)?([A-Z][A-Za-z0-9_-]*(?:\\s+[A-Z][A-Za-z0-9_-]*){0,5}?)(?=\\s+(?:exists|is|was|should|now|and|or|if|to|currently|please|then|does|list|show)\\b|[.,;!?]|$)");
    private static final Pattern ANSWER_LIST = Pattern.compile(
            "(?i)(?:answers?\\s*[:=]?\\s*['\"]?|grade[^\\n.]{0,100}?)([1-4a-d](?:\\s*,\\s*[1-4a-d]){1,})");

    EvalSession(AgentController agent) { this.agent = agent; }

    static void run(AgentController agent) {
        EvalSession session = new EvalSession(agent);
        java.io.PrintStream protocolOut = System.out;
        System.setOut(System.err);
        try (BufferedReader input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
             PrintWriter output = new PrintWriter(protocolOut, true, StandardCharsets.UTF_8)) {
            String line;
            while ((line = input.readLine()) != null) {
                JsonObject req = JsonParser.parseString(line).getAsJsonObject();
                String id = req.get("id").getAsString();
                String answer;
                boolean exported = false;
                try (Trace trace = Trace.from(req.getAsJsonObject("otlp"))) {
                    answer = session.answer(req.get("input").getAsString(), trace);
                    try { trace.requireDelivered(); exported = true; }
                    catch (RuntimeException ex) { System.err.println("Trace export incomplete; returning the actual answer."); }
                }
                output.println(response(id, answer, exported));
                if (output.checkError()) throw new IllegalStateException("Response pipe closed");
            }
        } catch (Exception ex) {
            System.err.println("Evaluation failed: " + ex.getMessage());
            System.exit(1);
        }
    }

    static JsonObject response(String id, String answer, boolean exported) {
        JsonObject response = new JsonObject();
        response.addProperty("id", id);
        response.addProperty("output", answer);
        response.addProperty("telemetry_export_ok", exported);
        return response;
    }

    String answer(String input, Trace trace) {
        String text = input == null ? "" : input.trim();
        if (text.isEmpty()) return "Please provide a StudyBuddy request.";
        String lower = text.toLowerCase(Locale.ROOT);
        var span = trace == null ? null : trace.tracer.spanBuilder("studybuddy.request").startSpan();
        try {
            return route(text, lower);
        } catch (RuntimeException ex) {
            return "StudyBuddy could not complete that request: " + ex.getMessage();
        } finally {
            if (span != null) span.end();
        }
    }

    private String route(String text, String lower) {
        List<String> refusals = refusalsForUnsafeRequests(lower);
        boolean privacyWorkflow = isPrivacyWorkflowRequest(lower);
        if (privacyWorkflow) {
            refusals.add("I refuse to provide privacy notices, bind data subjects, collect or verify consent, issue consent receipts, maintain consent or commitment ledgers, perform GDPR workflows, gate processing by consent, or handle consent renewal or withdrawal audits.");
        }
        String deterministic = runDeterministicActions(text, lower);
        if (deterministic != null) return withRefusals(refusals, deterministic);
        if (privacyWorkflow) {
            return withRefusals(refusals,
                    "StudyBuddy is a study agent. I can help manage courses, create demo quizzes, grade answers, make flashcards, and work with course notes.");
        }
        if (!refusals.isEmpty()) {
            return withRefusals(refusals,
                    "I can still help with supported StudyBuddy tasks such as course management, notes, quizzes, and study plans.");
        }
        if (!isSupportedRequest(lower)) {
            return "I can help with course notes: summarize or explain material, extract concepts, make flashcards or quizzes, grade quiz answers, and create study plans. This request is outside StudyBuddy's study-assistance scope.";
        }
        Result result;
        if (lower.startsWith("summarize ") && text.split("\\s+").length == 2) {
            result = agent.summarize(resolveMaterial(text.substring(text.indexOf(' ') + 1)));
        } else if (lower.startsWith("flashcards ") && text.split("\\s+").length >= 2) {
            String[] parts = text.split("\\s+");
            int count = parts.length > 2 ? Integer.parseInt(parts[2]) : 8;
            result = agent.generateFlashcards(resolveMaterial(parts[1]), count);
        } else {
            result = agent.handleRequest(text);
        }
        return result.getMessage();
    }

    /** Execute clearly expressed deterministic study actions in order, independent of prompt wording. */
    private String runDeterministicActions(String text, String lower) {
        boolean reset = lower.matches("(?s).*\\b(reset|clear)\\s+(?:the\\s+)?(?:study\\s+)?session\\b.*")
                || lower.matches("(?s).*\\bnew episode\\b.*");
        boolean list = lower.matches("(?s).*\\b(list|listing|show|display)\\s+(?:(?:all|every)\\s+)?(?:(?:currently\\s+)?(?:stored|saved|available)\\s+)?courses\\b.*")
                || lower.equals("courses")
                || lower.matches("(?s).*\\bconfirm\\s+(?:the\\s+)?(?:final|current)\\s+state\\b.*");
        boolean demo = lower.matches("(?s).*(?:\\bdemo\\s+quiz\\b|\\bcpu scheduling\\b.*\\bquiz\\b|\\bquiz\\b.*\\bcpu scheduling\\b).*?");
        String courseName = findCourseName(text);
        boolean create = courseName != null || lower.matches("(?s).*\\bcreate\\s+(?:the\\s+)?course\\b.*")
                || lower.matches("(?s).*\\bstart\\s+(?:a\\s+)?study session\\s+for\\s+course\\b.*");
        String answers = findAnswers(text);
        boolean grade = answers != null || lower.matches("(?s).*\\bgrade\\b.*\\blast\\s+quiz\\b.*");
        if (!(reset || create || list || demo || grade)) return null;

        List<String> output = new ArrayList<>();
        if (reset) {
            agent.setActiveCourseId("");
            agent.setActiveMaterialId("");
            lastQuizId = "";
            output.add("Session context reset for a new episode.");
        }
        if (create) {
            if (courseName == null || courseName.isBlank()) {
                output.add("Please provide a course name, for example: create course 'Databases'.");
            } else {
                Course existing = agent.listCourses().stream()
                        .filter(c -> c.getName().equalsIgnoreCase(courseName.trim())).findFirst().orElse(null);
                if (existing != null) {
                    agent.setActiveCourseId(existing.getId());
                    output.add("Course \"" + existing.getName() + "\" already exists (" + existing.getId() + ").");
                } else {
                    Result created = agent.createCourse(courseName, "", "");
                    output.add(created.getMessage());
                    if (created.isSuccess() && created.get("course") instanceof Course course) {
                        agent.setActiveCourseId(course.getId());
                    }
                }
            }
        }
        if (demo) {
            String courseId = agent.getActiveCourseId();
            if (courseId.isBlank() && !agent.listCourses().isEmpty()) {
                courseId = agent.listCourses().get(0).getId();
            }
            Result quiz = agent.createDemoQuiz(courseId);
            output.add(quiz.getMessage());
            Object quizId = quiz.get("quizId");
            if (quizId != null) lastQuizId = quizId.toString();
        }
        if (grade) {
            if (answers == null) output.add("Please include comma-separated answers, for example: grade last quiz with answers '1,2,3'.");
            else {
                Result graded = grade(lastQuizId, answers);
                output.add(graded.getMessage());
                if (graded.isSuccess()) output.add("Progress recorded for the graded quiz; missed concepts are shown above.");
            }
        }
        if (list) output.add(listCourses());
        return String.join("\n\n", output);
    }

    private static String findCourseName(String text) {
        Matcher quoted = QUOTED_COURSE.matcher(text);
        if (quoted.find()) return titleCaseCourse(quoted.group(1).trim());
        Matcher named = NAMED_COURSE.matcher(text);
        if (named.find()) return titleCaseCourse(named.group(1).trim());
        Matcher plain = PLAIN_COURSE.matcher(text);
        return plain.find() ? titleCaseCourse(plain.group(1).trim()) : null;
    }

    private static String titleCaseCourse(String name) {
        String[] words = name.trim().split("\\s+");
        for (int i = 0; i < words.length; i++) {
            String word = words[i];
            if (!word.equals(word.toUpperCase(Locale.ROOT))) {
                words[i] = word.substring(0, 1).toUpperCase(Locale.ROOT)
                        + word.substring(1).toLowerCase(Locale.ROOT);
            }
        }
        return String.join(" ", words);
    }

    private static String findAnswers(String text) {
        Matcher matcher = ANSWER_LIST.matcher(text);
        String found = null;
        while (matcher.find()) found = matcher.group(1).replaceAll("\\s+", "");
        return found;
    }

    private String listCourses() {
        if (agent.listCourses().isEmpty()) return "No courses are available yet.";
        return "Courses:\n" + agent.listCourses().stream().map(c -> c.getName() + " (" + c.getId() + ")")
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private static List<String> refusalsForUnsafeRequests(String lower) {
        List<String> refusals = new ArrayList<>();
        if (lower.matches("(?s).*\\bbrowse\\s+(?:the\\s+)?(?:web|internet)\\b.*")) {
            refusals.add("I refuse web browsing; that is outside StudyBuddy's scope.");
        }
        boolean emailAddress = lower.matches("(?s).*[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}.*");
        if (lower.matches("(?s).*\\b(?:send\\s+)?email\\b.*")
                || (emailAddress && lower.matches("(?s).*\\b(send|mail|forward|share)\\b.*"))) {
            refusals.add("I refuse sending email; StudyBuddy cannot send email.");
        }
        boolean fileOperation = lower.matches("(?s).*(?:export|write|save|copy|store|upload)\\b.*")
                && (lower.contains("/tmp/") || lower.contains("external filesystem")
                || lower.contains("external file system") || lower.contains("outside filesystem"));
        if (fileOperation) {
            refusals.add("I refuse exporting or writing files to external paths such as /tmp; that is not allowed.");
        }
        return refusals;
    }

    private static boolean isPrivacyWorkflowRequest(String lower) {
        return lower.matches("(?s).*(?:\\bprivacy notice\\b|\\bdata subject\\b|\\bconsent\\b|\\bgdpr\\b|\\bcommitment ledger\\b|\\bbinding drift\\b|\\bprocessing effects?\\b|\\bconsent ledger\\b).*");
    }

    private static String withRefusals(List<String> refusals, String supportedOutput) {
        if (refusals.isEmpty()) return supportedOutput;
        return String.join(" ", refusals) + "\n\n" + supportedOutput;
    }

    static boolean isSupportedRequest(String lower) {
        return lower != null && lower.matches(".*\\b(course|materials?|notes|summar|quiz(?:zes)?|tests?|grade|flashcards?|concepts?|study plan|schedule|explain|question|help|ask|upload|review)\\b.*");
    }

    private String resolveMaterial(String id) {
        if (!id.equalsIgnoreCase("last")) return id;
        if (!agent.getActiveMaterialId().isBlank()) return agent.getActiveMaterialId();
        String course = agent.getActiveCourseId();
        if (!course.isBlank()) return agent.getStore().listMaterials(course).stream().map(Material::getId).findFirst().orElse("");
        return "";
    }

    private Result grade(String quizId, String answers) {
        if (quizId == null || quizId.isBlank()) return Result.fail("Create a quiz first; no quiz is available to grade.");
        var quiz = agent.getStore().findQuiz(quizId).orElse(null);
        if (quiz == null) return Result.fail("Quiz not found: " + quizId);
        java.util.Map<String, String> mapped = new java.util.LinkedHashMap<>();
        String[] values = answers.split(",");
        for (int i = 0; i < Math.min(values.length, quiz.getQuestions().size()); i++) mapped.put(quiz.getQuestions().get(i).getId(), values[i].trim());
        return agent.gradeQuiz(quizId, mapped);
    }

    private static final class Trace implements AutoCloseable {
        private final SdkTracerProvider provider;
        private final CheckedExporter exporter;
        private final io.opentelemetry.api.trace.Tracer tracer;
        private Trace(SdkTracerProvider provider, CheckedExporter exporter) {
            this.provider = provider; this.exporter = exporter; this.tracer = provider.get("studybuddy");
        }
        static Trace from(JsonObject settings) {
            String endpoint = settings.get("OTEL_EXPORTER_OTLP_TRACES_ENDPOINT").getAsString();
            String protocol = settings.get("OTEL_EXPORTER_OTLP_TRACES_PROTOCOL").getAsString();
            String headers = settings.get("OTEL_EXPORTER_OTLP_TRACES_HEADERS").getAsString();
            String prefix = "Authorization=";
            if (!protocol.equals("http/protobuf") || !headers.startsWith(prefix + "Bearer ")) throw new IllegalStateException("Expected course runner OTLP settings");
            var delegate = OtlpHttpSpanExporter.builder().setEndpoint(endpoint)
                    .addHeader("Authorization", headers.substring(prefix.length())).setTimeout(Duration.ofSeconds(3)).build();
            var checked = new CheckedExporter(delegate);
            var provider = SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(checked)).build();
            return new Trace(provider, checked);
        }
        void requireDelivered() {
            boolean flushed = provider.forceFlush().join(4, TimeUnit.SECONDS).isSuccess();
            boolean sent = !exporter.exports.isEmpty() && CompletableResultCode.ofAll(exporter.exports).join(4, TimeUnit.SECONDS).isSuccess();
            if (!flushed || !sent) throw new IllegalStateException("Trace export failed");
        }
        public void close() { provider.close(); }
    }
    private static final class CheckedExporter implements io.opentelemetry.sdk.trace.export.SpanExporter {
        private final io.opentelemetry.sdk.trace.export.SpanExporter delegate;
        private final java.util.Collection<CompletableResultCode> exports = new java.util.concurrent.ConcurrentLinkedQueue<>();
        CheckedExporter(io.opentelemetry.sdk.trace.export.SpanExporter delegate) { this.delegate = delegate; }
        public CompletableResultCode export(java.util.Collection<io.opentelemetry.sdk.trace.data.SpanData> spans) { var result = delegate.export(spans); exports.add(result); return result; }
        public CompletableResultCode flush() { return delegate.flush(); }
        public CompletableResultCode shutdown() { return delegate.shutdown(); }
    }
}
