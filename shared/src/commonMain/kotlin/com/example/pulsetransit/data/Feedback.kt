package com.example.pulsetransit.data

import io.ktor.http.encodeURLParameter

/** "Send feedback" in Settings: an email to the developer, opened in the user's own mail app. */
object Feedback {
    /**
     * The developer's address. The source holds it with every character moved one up, so that
     * neither the repository nor the app's binary carries it where address harvesters look. It is
     * not a secret: the user's mail app shows it.
     */
    val email: String by lazy { SHIFTED_ADDRESS.map { it - 1 }.joinToString("") }

    private const val SHIFTED_ADDRESS = "ebofjmcfmmpofxpseAhnbjm/dpn"
    private const val SUBJECT = "PulseTransit feedback"

    /**
     * The `mailto:` link, with room to write above a line naming the app's version and the
     * [device] (its system and model), which is what a bug report most often lacks.
     */
    fun mailto(
        appVersion: String,
        device: String,
    ): String {
        val body = "\n\n\nPulseTransit $appVersion, $device"
        return "mailto:$email?subject=${SUBJECT.encodeURLParameter()}&body=${body.encodeURLParameter()}"
    }
}
