package uz.tayanch.app.ui.exam

import java.util.UUID
import uz.tayanch.app.data.TestEndSender
import uz.tayanch.app.data.dto.TestEndRequest

enum class ExamPlace { QUIZ, FLASHCARDS, ARENA }

/** Tells the server that a test ended early; the message survives offline and a restart. */
class ExamReporter(private val sender: TestEndSender) {

    /** [questionIds] in the order they were shown: the server counts the sitting from the first. */
    fun broken(place: ExamPlace, breach: Breach, questionIds: List<String> = emptyList()) { send(place, breach.name, questionIds) }

    fun quit(place: ExamPlace, questionIds: List<String>) { send(place, "QUIT", questionIds) }

    private fun send(place: ExamPlace, reason: String, questionIds: List<String>) =
        sender.send(TestEndRequest(UUID.randomUUID().toString().replace("-", ""), place.name, reason, questionIds))
}
