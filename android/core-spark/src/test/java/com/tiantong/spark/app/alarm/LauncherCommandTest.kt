package com.tiantong.spark.app.alarm

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherCommandTest {
    @Test fun launcherOnly() {
        val command = requireNotNull(LauncherCommand.forPackage("org.example.my_app"))
        assertTrue(command.startsWith("/system/bin/am start -W --user current "))
        assertTrue(command.endsWith("-p org.example.my_app"))
        assertFalse(command.contains("settings") || command.contains("monkey"))
        for (bad in listOf("", "org.bad name", "a.b;exit", "a..b", "a\nb", "-n")) {
            assertNull(LauncherCommand.forPackage(bad))
        }
    }

    @Test fun checksActivityManagerResult() {
        assertTrue(LauncherCommand.succeeded("Starting: Intent\nStatus: ok\nComplete"))
        assertTrue(LauncherCommand.succeeded("Warning: Activity not started, task brought to front\nStatus: ok"))
        for (bad in listOf(null, "", "Starting: Intent", "Error: unable to resolve Intent", "Status: timeout")) {
            assertFalse(LauncherCommand.succeeded(bad))
        }
    }
}
