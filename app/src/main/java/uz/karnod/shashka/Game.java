package uz.karnod.shashka;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Russian draughts. Squares are 0..63 (row * 8 + column), row 0 is White's first rank.
 * 1 white man, 2 white king, -1 black man, -2 black king.
 */
final class Game {
    static final int WHITE = 1, BLACK = -1, DRAW = 2;
    private static final int[][] DIRS = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    static final class Move {
        final int[] path;
        final int[] captured;

        Move(int[] path, int[] captured) {
            this.path = path;
            this.captured = captured;
        }

        int from() { return path[0]; }
        int to() { return path[path.length - 1]; }

        String encode() {
            StringBuilder s = new StringBuilder();
            for (int square : path) s.append(s.length() == 0 ? "" : "-").append(square);
            return s.toString();
        }
    }

    final int[] board = new int[64];
    final List<Move> history = new ArrayList<>();
    int turn = WHITE;
    /** 0 while the game goes on, otherwise WHITE, BLACK or DRAW. */
    int winner;
    /** Number of the IDF draw card the game started from, 0 for the ordinary start. */
    int card;
    /** Moves of a short card that were made before the players' own moves. */
    int baseMoves;
    /** Pieces a relocation card moved: {side, from, to}. */
    final List<int[]> placed = new ArrayList<>();
    private int quietKingMoves;
    private final List<String> positions = new ArrayList<>();

    Game() {
        for (int i = 0; i < 64; i++) {
            if (!dark(i)) continue;
            if (i / 8 < 3) board[i] = 1;
            if (i / 8 > 4) board[i] = -1;
        }
        positions.add(key());
    }

    /** Starts from a card of the draw table. */
    Game(int number) {
        this();
        card = number;
        String[] parts = Cards.get(number).split(" ");
        if (parts[0].equals("S")) {
            for (int i = 1; i < parts.length; i++) {
                int file = parts[i].charAt(0) - 'a';
                int to = square(parts[i].substring(1));
                Move found = null;
                for (Move m : moves()) {
                    if (m.from() % 8 == file && m.to() == to) {
                        if (found != null) throw new IllegalStateException("ambiguous " + parts[i] + " in card " + number);
                        found = m;
                    }
                }
                if (found == null) throw new IllegalStateException("illegal " + parts[i] + " in card " + number);
                play(found);
            }
            baseMoves = history.size();
        } else {
            int[] piece = new int[2], from = new int[2], to = new int[2];
            boolean[] moved = new boolean[2];
            for (int side = 0; side < 2; side++) {
                String token = parts[1 + side];
                if (token.equals("---")) continue;
                from[side] = square(token.substring(0, 2));
                to[side] = square(token.substring(3));
                piece[side] = board[from[side]];
                moved[side] = true;
                if (piece[side] * (side == 0 ? 1 : -1) <= 0) throw new IllegalStateException("no piece " + token);
            }
            for (int side = 0; side < 2; side++) if (moved[side]) board[from[side]] = 0;
            for (int side = 0; side < 2; side++) {
                if (!moved[side]) continue;
                if (board[to[side]] != 0) throw new IllegalStateException("occupied in card " + number);
                board[to[side]] = piece[side];
                placed.add(new int[]{side == 0 ? WHITE : BLACK, from[side], to[side]});
            }
            turn = WHITE;
            positions.clear();
            positions.add(key());
            if (generate(board, turn).isEmpty()) winner = BLACK;
        }
    }

    /** "e3" to 20. */
    static int square(String name) {
        return (name.charAt(1) - '1') * 8 + name.charAt(0) - 'a';
    }

    static boolean dark(int square) {
        return (square / 8 + square % 8) % 2 == 0;
    }

    // ---------- moves ----------

    List<Move> moves() {
        if (winner != 0) return new ArrayList<>();
        return generate(board, turn);
    }

    static List<Move> generate(int[] board, int side) {
        List<Move> result = new ArrayList<>();
        for (int from = 0; from < 64; from++) {
            int piece = board[from];
            if (piece * side <= 0) continue;
            board[from] = 0;
            captures(board, from, piece, new ArrayList<>(Collections.singletonList(from)), new ArrayList<>(), result);
            board[from] = piece;
        }
        if (!result.isEmpty()) return result; // capturing is compulsory
        for (int from = 0; from < 64; from++) {
            int piece = board[from];
            if (piece * side <= 0) continue;
            boolean king = Math.abs(piece) == 2;
            for (int[] d : DIRS) {
                if (!king && d[0] != side) continue;
                for (int to = step(from, d); to >= 0 && board[to] == 0; to = step(to, d)) {
                    result.add(new Move(new int[]{from, to}, new int[0]));
                    if (!king) break;
                }
            }
        }
        return result;
    }

    private static int step(int square, int[] d) {
        int row = square / 8 + d[0], col = square % 8 + d[1];
        return row < 0 || row > 7 || col < 0 || col > 7 ? -1 : row * 8 + col;
    }

    /** Captured pieces stay on the board until the move ends and cannot be jumped twice. */
    private static void captures(int[] board, int at, int piece, List<Integer> path, List<Integer> taken,
                                 List<Move> out) {
        boolean king = Math.abs(piece) == 2;
        boolean found = false;
        for (int[] d : DIRS) {
            int victim = step(at, d);
            while (king && victim >= 0 && board[victim] == 0) victim = step(victim, d);
            if (victim < 0 || board[victim] * piece >= 0 || taken.contains(victim)) continue;
            List<Integer> landings = new ArrayList<>();
            for (int to = step(victim, d); to >= 0 && board[to] == 0; to = step(to, d)) {
                landings.add(to);
                if (!king) break;
            }
            if (landings.isEmpty()) continue;
            found = true;
            taken.add(victim);
            // A king must land where it can go on capturing, if such a square exists.
            List<Integer> further = new ArrayList<>();
            for (int to : landings) if (canCapture(board, to, promoted(piece, to), taken)) further.add(to);
            for (int to : further.isEmpty() ? landings : further) {
                path.add(to);
                captures(board, to, promoted(piece, to), path, taken, out);
                path.remove(path.size() - 1);
            }
            taken.remove(taken.size() - 1);
        }
        if (!found && !taken.isEmpty()) out.add(new Move(array(path), array(taken)));
    }

    private static boolean canCapture(int[] board, int at, int piece, List<Integer> taken) {
        boolean king = Math.abs(piece) == 2;
        for (int[] d : DIRS) {
            int victim = step(at, d);
            while (king && victim >= 0 && board[victim] == 0) victim = step(victim, d);
            if (victim < 0 || board[victim] * piece >= 0 || taken.contains(victim)) continue;
            int to = step(victim, d);
            if (to >= 0 && board[to] == 0) return true;
        }
        return false;
    }

    private static int promoted(int piece, int square) {
        if (piece == 1 && square / 8 == 7) return 2;
        if (piece == -1 && square / 8 == 0) return -2;
        return piece;
    }

    private static int[] array(List<Integer> list) {
        int[] a = new int[list.size()];
        for (int i = 0; i < a.length; i++) a[i] = list.get(i);
        return a;
    }

    static void apply(int[] board, Move move) {
        int piece = board[move.from()];
        board[move.from()] = 0;
        for (int square : move.captured) board[square] = 0;
        for (int i = 1; i < move.path.length; i++) piece = promoted(piece, move.path[i]);
        board[move.to()] = piece;
    }

    void play(Move move) {
        boolean kingMove = Math.abs(board[move.from()]) == 2;
        apply(board, move);
        history.add(move);
        turn = -turn;
        quietKingMoves = kingMove && move.captured.length == 0 ? quietKingMoves + 1 : 0;
        String key = key();
        positions.add(key);
        if (generate(board, turn).isEmpty()) winner = -turn;
        else if (quietKingMoves >= 30 || Collections.frequency(positions, key) >= 3) winner = DRAW;
    }

    private String key() {
        StringBuilder s = new StringBuilder().append(turn);
        for (int p : board) s.append((char) ('c' + p));
        return s.toString();
    }

    // ---------- saving ----------

    String save() {
        StringBuilder s = new StringBuilder();
        if (card > 0) s.append('C').append(card).append('|');
        for (int i = baseMoves; i < history.size(); i++) s.append(history.get(i).encode()).append(';');
        return s.toString();
    }

    /** Replays a saved game without its last {@code drop} moves. */
    static Game load(String saved, int drop) {
        int number = 0;
        if (saved.startsWith("C")) {
            number = Integer.parseInt(saved.substring(1, saved.indexOf('|')));
            saved = saved.substring(saved.indexOf('|') + 1);
        }
        Game game = number > 0 ? new Game(number) : new Game();
        String[] parts = saved.isEmpty() ? new String[0] : saved.split(";");
        for (int i = 0; i < parts.length - drop; i++) {
            Move found = null;
            for (Move m : game.moves()) if (m.encode().equals(parts[i])) found = m;
            if (found == null) break;
            game.play(found);
        }
        return game;
    }

    // ---------- computer ----------

    /** level: 0 easy, 1 medium, 2 hard. */
    static Move choose(int[] position, int side, int level, Random random) {
        int[] board = position.clone();
        List<Move> moves = generate(board, side);
        if (moves.isEmpty()) return null;
        if (moves.size() == 1) return moves.get(0);
        if (level == 0 && random.nextInt(3) == 0) return moves.get(random.nextInt(moves.size()));
        Collections.shuffle(moves, random);
        int depth = level == 0 ? 1 : level == 1 ? 4 : 7;
        int best = -1000000;
        Move choice = moves.get(0);
        for (Move m : moves) {
            int[] next = board.clone();
            apply(next, m);
            int score = -search(next, -side, depth - 1, -1000000, -best);
            if (score > best) {
                best = score;
                choice = m;
            }
        }
        return choice;
    }

    private static int search(int[] board, int side, int depth, int alpha, int beta) {
        List<Move> moves = generate(board, side);
        if (moves.isEmpty()) return -100000 - depth;
        // Never stop in the middle of an exchange.
        if (depth <= 0 && (moves.get(0).captured.length == 0 || depth < -8)) return evaluate(board, side);
        for (Move m : moves) {
            int[] next = board.clone();
            apply(next, m);
            int score = -search(next, -side, depth - 1, -beta, -alpha);
            if (score >= beta) return score;
            if (score > alpha) alpha = score;
        }
        return alpha;
    }

    private static int evaluate(int[] board, int side) {
        int total = 0;
        for (int i = 0; i < 64; i++) {
            int p = board[i];
            if (p == 0) continue;
            int sign = p > 0 ? 1 : -1;
            int row = p > 0 ? i / 8 : 7 - i / 8;
            int col = i % 8;
            int value = Math.abs(p) == 2 ? 300 : 100 + row * 4 + (row == 0 ? 8 : 0);
            if (col >= 2 && col <= 5) value += 3;
            total += sign * value;
        }
        return total * side;
    }
}
