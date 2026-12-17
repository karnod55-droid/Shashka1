package uz.karnod.shashka;

import java.util.List;
import java.util.Random;

public class GameTest {
    static long perft(int[] board, int side, int depth) {
        List<Game.Move> moves = Game.generate(board, side);
        if (depth == 1) return moves.size();
        long n = 0;
        for (Game.Move m : moves) {
            int[] next = board.clone();
            Game.apply(next, m);
            n += perft(next, -side, depth - 1);
        }
        return n;
    }

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    static int sq(String name) {
        return (name.charAt(1) - '1') * 8 + name.charAt(0) - 'a';
    }

    public static void main(String[] args) {
        // Reference move counts for Russian draughts from the starting position.
        long[] expected = {7, 49, 302, 1469, 7482, 37986, 190146};
        Game start = new Game();
        for (int d = 1; d <= expected.length; d++) {
            long n = perft(start.board, Game.WHITE, d);
            System.out.println("depth " + d + ": " + n);
            check(n == expected[d - 1], "perft " + d);
        }

        // A man captures backwards.
        int[] b = new int[64];
        b[sq("e5")] = 1;
        b[sq("d4")] = -1;
        List<Game.Move> moves = Game.generate(b, Game.WHITE);
        check(moves.size() == 1 && moves.get(0).to() == sq("c3"), "backward capture");

        // A man that reaches the last row while capturing goes on as a king.
        b = new int[64];
        b[sq("b6")] = 1;
        b[sq("c7")] = -1;
        b[sq("f6")] = -1;
        moves = Game.generate(b, Game.WHITE);
        check(!moves.isEmpty() && moves.get(0).captured.length == 2, "promotion during capture");
        Game.apply(b, moves.get(0));
        check(b[moves.get(0).to()] == 2, "becomes king");

        // A flying king must land where it can continue.
        b = new int[64];
        b[sq("a1")] = 2;
        b[sq("c3")] = -1;
        b[sq("d6")] = -1;
        moves = Game.generate(b, Game.WHITE);
        for (Game.Move m : moves) check(m.captured.length == 2 && m.path[1] == sq("e5"), "king continues");

        // Whole games between computer players stay legal and end.
        Random random = new Random(1);
        for (int g = 0; g < 20; g++) {
            Game game = new Game();
            for (int ply = 0; ply < 400 && game.winner == 0; ply++) {
                Game.Move m = Game.choose(game.board, game.turn, g % 2, random);
                game.play(m);
            }
            Game copy = Game.load(game.save(), 0);
            check(java.util.Arrays.equals(copy.board, game.board) && copy.turn == game.turn, "save and load");
        }
        int wins = 0;
        for (int g = 0; g < 4; g++) {
            Game game = new Game();
            for (int ply = 0; ply < 300 && game.winner == 0; ply++) {
                game.play(Game.choose(game.board, game.turn, game.turn == Game.WHITE ? 2 : 0, random));
            }
            if (game.winner == Game.WHITE) wins++;
        }
        check(wins >= 3, "hard beats easy: " + wins);
        // Every card of the IDF draw table must give a legal starting position.
        int shortCards = 0;
        for (int n = 1; n <= Cards.COUNT; n++) {
            Game g = new Game(n);
            int white = 0, black = 0;
            for (int p : g.board) {
                if (p > 0) white++;
                if (p < 0) black++;
            }
            check(g.baseMoves > 0 ? white > 8 && black > 8 : white == 12 && black == 12, "pieces in card " + n);
            check(g.winner == 0 && !g.moves().isEmpty(), "playable card " + n);
            if (g.baseMoves > 0) shortCards++;
            check(g.baseMoves == 0 || g.history.size() == g.baseMoves, "base moves " + n);
            Game copy = Game.load(g.save(), 0);
            check(java.util.Arrays.equals(copy.board, g.board) && copy.turn == g.turn && copy.card == n, "card load " + n);
            // The card followed by some play still saves and loads.
            for (int ply = 0; ply < 12 && g.winner == 0; ply++) g.play(Game.choose(g.board, g.turn, 0, random));
            copy = Game.load(g.save(), 0);
            check(java.util.Arrays.equals(copy.board, g.board) && copy.turn == g.turn && copy.history.size() == g.history.size(),
                    "card replay " + n);
            Game back = Game.load(g.save(), 100);
            check(back.history.size() == back.baseMoves, "undo stops at the card " + n);
        }
        System.out.println("Cards: " + shortCards + " opening cards, " + (Cards.COUNT - shortCards) + " position cards");
        check(Cards.label(780).equals("XXX-26") && Cards.label(27).equals("II-1"), "card labels");
        System.out.println("All tests passed");
    }
}
