package org.cvepath.experiment;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApplicationTest {

    private final PrintStream originalOut = System.out;
    private final ByteArrayOutputStream capturedOut = new ByteArrayOutputStream();

    @BeforeEach
    void captureStdout() {
        System.setOut(new PrintStream(capturedOut));
    }

    @AfterEach
    void restoreStdout() {
        System.setOut(originalOut);
    }

    @Test
    void startupMessageIsDefined() {
        assertEquals("CVE-Path experiment application started successfully.", Application.STARTUP_MESSAGE);
    }

    @Test
    void mainRunsAndPrintsStartupMessage() {
        Application.main(new String[0]);

        String output = capturedOut.toString();
        assertTrue(output.contains(Application.STARTUP_MESSAGE), "main() must print the startup message");
    }
}
