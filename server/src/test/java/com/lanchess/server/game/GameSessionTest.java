package com.lanchess.server.game;

import com.lanchess.common.model.ColorChoice;
import com.lanchess.common.model.GameSettings;
import com.lanchess.common.model.PieceColor;
import com.lanchess.common.model.Termination;
import com.lanchess.server.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameSessionTest {
    static final GameSettings ONE_PLUS_TWO = new GameSettings(60, 2, true, ColorChoice.RANDOM, true, true, true, true);

    final AtomicLong now = new AtomicLong(1_000_000);
    final GameSession g = new GameSession(1, ONE_PLUS_TWO, 10, 20, now::get);

    private void play(String... ucis) {
        for (String u : ucis) g.move(g.toMove(), u);
    }

    @Test
    void foolsMateIsCheckmate() {
        play("f2f3", "e7e5", "g2g4");
        GameSession.Played p = g.move(PieceColor.BLACK, "d8h4");
        assertEquals("Qh4#", p.san());
        var o = g.outcome().orElseThrow();
        assertEquals(Termination.CHECKMATE, o.termination());
        assertEquals(PieceColor.BLACK, o.winner());
        assertEquals("0-1", o.result());
        assertEquals("1. f3 e5 2. g4 Qh4#", g.movetext());
        assertThrows(ServiceException.class, () -> g.move(PieceColor.WHITE, "a2a3"));
    }

    @Test
    void rejectsIllegalAndOutOfTurnMoves() {
        assertThrows(ServiceException.class, () -> g.move(PieceColor.BLACK, "e7e5"));
        assertThrows(ServiceException.class, () -> g.move(PieceColor.WHITE, "e2e5"));
        assertThrows(ServiceException.class, () -> g.move(PieceColor.WHITE, "garbage"));
        assertEquals(0, g.ply());
    }

    @Test
    void promotionNeedsPieceAndProducesSan() {
        g.loadFen("8/4P2k/8/8/8/8/8/4K3 w - - 0 1");
        GameSession.Played p = g.move(PieceColor.WHITE, "e7e8n");
        assertEquals("e8=N", p.san());
    }

    @Test
    void stalemateAndInsufficientMaterialAreDraws() {
        g.loadFen("7k/8/6Q1/8/8/8/8/K7 w - - 0 1");
        g.move(PieceColor.WHITE, "g6f7");
        assertEquals(Termination.STALEMATE, g.outcome().orElseThrow().termination());

        GameSession g2 = new GameSession(2, ONE_PLUS_TWO, 1, 2, now::get);
        g2.loadFen("8/8/8/8/8/1k6/8/Kq6 w - - 0 1");
        g2.move(PieceColor.WHITE, "a1b1");
        var o = g2.outcome().orElseThrow();
        assertEquals(Termination.INSUFFICIENT_MATERIAL, o.termination());
        assertNull(o.winner());
    }

    @Test
    void threefoldRepetitionEndsGame() {
        play("g1f3", "g8f6", "f3g1", "f6g8", "g1f3", "g8f6", "f3g1");
        assertTrue(g.outcome().isEmpty());
        play("f6g8");
        assertEquals(Termination.THREEFOLD_REPETITION, g.outcome().orElseThrow().termination());
    }

    @Test
    void clockChargesElapsedTimeAndAddsIncrement() {
        now.addAndGet(5_000);
        GameSession.Played p = g.move(PieceColor.WHITE, "e2e4");
        assertEquals(57_000, p.whiteMs());
        assertEquals(60_000, p.blackMs());
        now.addAndGet(10_000);
        assertEquals(50_000, g.remainingNow(PieceColor.BLACK));
        assertEquals(57_000, g.remainingNow(PieceColor.WHITE));
    }

    @Test
    void flagFallLosesUnlessOpponentCannotMate() {
        now.addAndGet(59_000);
        assertTrue(g.flagFallen().isEmpty());
        now.addAndGet(2_000);
        var o = g.flagFallen().orElseThrow();
        assertEquals(Termination.TIMEOUT, o.termination());
        assertEquals(PieceColor.BLACK, o.winner());

        GameSession lone = new GameSession(3, ONE_PLUS_TWO, 1, 2, now::get);
        lone.loadFen("4k3/8/8/8/8/8/8/4K2Q w - - 0 1"); // white flags, black has a bare king
        now.addAndGet(61_000);
        var draw = lone.flagFallen().orElseThrow();
        assertEquals(Termination.TIMEOUT_INSUFFICIENT, draw.termination());
        assertNull(draw.winner());
    }

    @Test
    void takebackUndoesToRequestersTurn() {
        play("e2e4", "e7e5");
        assertEquals(1, g.takebackPlies(PieceColor.BLACK));
        assertEquals(2, g.takebackPlies(PieceColor.WHITE));
        g.undo(g.takebackPlies(PieceColor.WHITE));
        assertEquals(0, g.ply());
        assertEquals(PieceColor.WHITE, g.toMove());
        assertEquals(0, g.takebackPlies(PieceColor.BLACK));
        assertFalse(g.outcome().isPresent());
    }
}
