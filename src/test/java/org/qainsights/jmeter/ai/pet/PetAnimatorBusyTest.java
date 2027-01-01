package org.qainsights.jmeter.ai.pet;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for the AI-chat busy animation in {@link PetAnimator}: the pet
 * reviews while the AI thinks, and the busy/test-run flags compose correctly
 * (ending one must never kill the other's animation).
 */
class PetAnimatorBusyTest {

    private static PetAnimator newAnimator() {
        return new PetAnimator(state -> 6); // every state has frames
    }

    /** Runs out any one-shot overlay so the base state shows through. */
    private static void runOutOneShot(PetAnimator animator) {
        for (int i = 0; i < 6 * PetAnimator.ONE_SHOT_LOOPS + 1; i++) {
            animator.tick();
        }
    }

    @Test
    void busyStartReviewsAndBusyEndIdles() {
        PetAnimator animator = newAnimator();
        animator.onBusyStarted();
        assertEquals(PetState.REVIEW, animator.currentState(),
                "chat analysis starts in review mode instead of borrowing the test-start jump");

        animator.onBusyEnded();
        assertEquals(PetState.IDLE, animator.currentState());
    }

    @Test
    void reviewFallsBackToIdleWhenMissing() {
        PetAnimator animator = new PetAnimator(
                state -> state == PetState.REVIEW ? 0 : 6);
        animator.onBusyStarted();
        assertEquals(PetState.IDLE, animator.currentState(),
                "pets without a REVIEW row must not borrow the test execution state");
    }

    @Test
    void busyStartDoesNotCutShortCelebration() {
        PetAnimator animator = newAnimator();
        animator.onTestStarted();
        runOutOneShot(animator);
        animator.onTestEnded();
        assertEquals(PetState.WAVING, animator.currentState());

        animator.onBusyStarted();
        assertEquals(PetState.WAVING, animator.currentState(),
                "an active celebration finishes before the pet settles into review");
        runOutOneShot(animator);
        assertEquals(PetState.REVIEW, animator.currentState());
    }

    @Test
    void busyEndDoesNotCutShortCelebration() {
        PetAnimator animator = newAnimator();
        animator.onBusyStarted();
        animator.onTestStarted();
        runOutOneShot(animator);
        animator.onTestEnded();
        assertEquals(PetState.WAVING, animator.currentState());

        animator.onBusyEnded();
        assertEquals(PetState.WAVING, animator.currentState(),
                "the completion celebration is not cancelled by the chat finishing");
        runOutOneShot(animator);
        assertEquals(PetState.IDLE, animator.currentState());
    }

    @Test
    void chatChangesDoNotRestartActiveTestAnimation() {
        PetAnimator animator = newAnimator();
        animator.onTestStarted();
        runOutOneShot(animator);
        animator.tick();
        animator.tick();
        int frameBefore = animator.frameIndex();

        animator.onBusyStarted();
        assertEquals(PetState.RUNNING, animator.currentState());
        assertEquals(frameBefore, animator.frameIndex(),
                "chat starting must not restart uninterrupted test execution");
        animator.onBusyEnded();
        assertEquals(PetState.RUNNING, animator.currentState());
        assertEquals(frameBefore, animator.frameIndex(),
                "chat finishing must not restart uninterrupted test execution");
    }

    @Test
    void dragIsNotInterruptedByChatBusyChanges() {
        PetAnimator animator = newAnimator();
        animator.onDragStarted();
        animator.onBusyStarted();
        assertEquals(PetState.RUNNING_RIGHT, animator.currentState());
        animator.onBusyEnded();
        assertEquals(PetState.RUNNING_RIGHT, animator.currentState());
        animator.onDragEnded();
        assertEquals(PetState.IDLE, animator.currentState());
    }

    @Test
    void dragEndResumesReviewWhenChatIsBusy() {
        PetAnimator animator = newAnimator();
        animator.onDragStarted();
        animator.onBusyStarted();
        animator.onDragEnded();
        assertEquals(PetState.REVIEW, animator.currentState());
    }

    @Test
    void endingBusyKeepsRunningWhenTestRuns() {
        PetAnimator animator = newAnimator();
        animator.onTestStarted();
        runOutOneShot(animator);
        animator.onBusyStarted();
        animator.onBusyEnded();

        assertEquals(PetState.RUNNING, animator.currentState(),
                "the test's animation must survive the chat finishing");
    }

    @Test
    void endingTestKeepsReviewingWhenChatBusy() {
        PetAnimator animator = newAnimator();
        animator.onBusyStarted();
        runOutOneShot(animator); // into REVIEW
        animator.onTestStarted();
        runOutOneShot(animator); // test takes the stage
        assertEquals(PetState.RUNNING, animator.currentState());
        animator.onTestEnded();
        runOutOneShot(animator); // the wave plays out

        assertEquals(PetState.REVIEW, animator.currentState(),
                "the chat's review animation resumes after the test finishes");

        animator.onBusyEnded();
        assertEquals(PetState.IDLE, animator.currentState());
    }

    @Test
    void endingBothReturnsToIdle() {
        PetAnimator animator = newAnimator();
        animator.onTestStarted();
        animator.onBusyStarted();
        animator.onTestEnded();
        animator.onBusyEnded();
        runOutOneShot(animator);

        assertEquals(PetState.IDLE, animator.currentState());
    }

    @Test
    void bootstrapExposesAnimatorOnlyWhenStarted() {
        PetBootstrap.resetForTest();
        assertNull(PetBootstrap.animator(), "no animator before the pet starts");
    }
}
