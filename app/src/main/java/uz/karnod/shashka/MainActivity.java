package uz.karnod.shashka;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.pm.PackageManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.Random;

public class MainActivity extends Activity implements ReaderLayout.Listener {
    private static final int MENU = 0, GAME = 1, SETTINGS = 2, HELP = 3, TALKBACK = 4, BLUETOOTH = 5, FLYING = 6;
    private static final int RU = 0, UZ = 1;
    private static final float[] RATES = {0.8f, 1f, 1.3f, 1.6f, 2f, 2.5f};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private SharedPreferences prefs;
    private Speaker speaker;
    private SoundPool sounds;
    private int moveSound, captureSound, winSound;
    private ReaderLayout root;
    private ScrollView scroll;
    private LinearLayout list;
    private BoardView board;
    private Game game;
    private int screen = MENU;
    private int lang;
    private String message = "";
    /** Squares already chosen for the move being entered. */
    private final List<Integer> path = new ArrayList<>();
    private boolean thinking;
    private int generation;
    private boolean talkbackAccepted;
    private long lastBack;
    private BtLink link;
    private int btColor = Game.WHITE;
    private Runnable afterPermission;
    private String btStatus = "";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        lang = prefs.getInt("lang", RU) == UZ ? UZ : RU;
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        speaker = new Speaker(this);
        configureSpeaker(RU);
        configureSpeaker(UZ);
        sounds = new SoundPool.Builder().setMaxStreams(4).setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()).build();
        moveSound = sounds.load(this, R.raw.move, 1);
        captureSound = sounds.load(this, R.raw.capture, 1);
        winSound = sounds.load(this, R.raw.win, 1);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(8), dp(8), dp(8), dp(24));
        board = new BoardView(this);
        board.setBackground(box(Color.rgb(70, 40, 22), Color.rgb(212, 170, 90), 3));
        for (CellView cell : board.cells) cell.setOnClickListener(v -> tap(((CellView) v).square));
        scroll = new ScrollView(this);
        scroll.addView(list);
        root = new ReaderLayout(this);
        root.listener = this;
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(34, 52, 96), Color.rgb(12, 16, 34)}));
        root.setFitsSystemWindows(true);
        root.addView(scroll);
        setContentView(root);
        if (prefs.contains("game")) game = Game.load(prefs.getString("game", ""), 0);
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean system = systemReaderOn();
        root.active = !system;
        if (system && !talkbackAccepted) {
            show(TALKBACK, tr("Рекомендуется отключить TalkBack или Jieshuo, чтобы игра работала со своим скринридером.",
                    "O'yin o'zining skrinrideri bilan ishlashi uchun TalkBack yoki Jieshuoni o'chirish tavsiya etiladi."), true);
        } else {
            String hello = tr("Шашки. Коснитесь, чтобы услышать. Двойное касание — выбрать.",
                    "Shashka. Eshitish uchun bosing. Tanlash uchun ikki marta bosing.");
            show(screen == TALKBACK ? MENU : screen, hello, true);
        }
        computerIfNeeded("");
    }

    @Override
    protected void onPause() {
        generation++;
        thinking = false;
        handler.removeCallbacksAndMessages(null);
        root.cancelPending();
        speaker.stop();
        sounds.autoPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        closeLink();
        speaker.shutdown();
        sounds.release();
        super.onDestroy();
    }

    /** The phone's back key is spoken first and works on the second press. */
    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastBack > 4000) {
            lastBack = now;
            announce(screen == MENU ? tr("Выход. Нажмите «Назад» ещё раз.", "Chiqish. Orqaga tugmasini yana bosing.")
                    : tr("Назад. Нажмите ещё раз.", "Orqaga. Yana bir marta bosing."));
            return;
        }
        lastBack = 0;
        if (screen == MENU) finish();
        else toMenu();
    }

    // ---------- speech ----------

    private String tr(String ru, String uz) {
        return lang == RU ? ru : uz;
    }

    private void configureSpeaker(int l) {
        speaker.configure(l, prefs.getString("engine" + l, ""), prefs.getString("voice" + l, ""),
                RATES[prefs.getInt("rate", 1)]);
    }

    private boolean systemReaderOn() {
        AccessibilityManager am = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
        return am != null && am.isTouchExplorationEnabled();
    }

    /** Uses TalkBack or Jieshuo if one is on, otherwise our own voice. */
    @SuppressWarnings("deprecation")
    private void announce(String text) {
        if (systemReaderOn()) handler.postDelayed(() -> root.announceForAccessibility(text), 500);
        else speaker.say(lang, text);
    }

    @Override
    public void onFocus(View item) {
        CharSequence text = item instanceof TextView ? ((TextView) item).getText() : item.getContentDescription();
        if (text != null) speaker.say(lang, text.toString());
    }

    @Override
    public void onSilence() {
        speaker.stop();
    }

    /** On the board a vertical swipe moves a row up or down; elsewhere it goes to the board. */
    @Override
    public int onSwipeVertical(int direction, int focus) {
        int first = root.items.indexOf(board.cells[board.squareAt(0)]);
        if (first < 0) {
            announce(message);
            return -1;
        }
        if (focus < first || focus >= first + 64) return direction < 0 ? first + 56 : first;
        int next = focus + 8 * direction;
        if (next >= first && next < first + 64) return next;
        announce(tr("Край доски.", "Doska cheti."));
        return -1;
    }

    // ---------- screens ----------

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable box(int fill, int stroke, int width) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(14));
        d.setStroke(dp(width), stroke);
        return d;
    }

    private void add(View view) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, dp(4), 0, dp(4));
        list.addView(view, params);
    }

    private void button(String label, Runnable action) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(20);
        b.setTextColor(Color.WHITE);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(64));
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        b.setStateListAnimator(null);
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_selected}, box(Color.rgb(10, 10, 10), Color.YELLOW, 5));
        background.addState(new int[]{}, box(Color.rgb(48, 78, 140), Color.rgb(212, 170, 90), 2));
        b.setBackground(background);
        b.setOnClickListener(v -> action.run());
        add(b);
        root.items.add(b);
    }

    private void title(String text) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(30);
        v.setTextColor(Color.rgb(255, 214, 120));
        v.setGravity(Gravity.CENTER);
        v.setPadding(0, dp(10), 0, dp(6));
        v.setOnClickListener(x -> announce(text));
        add(v);
        root.items.add(v);
    }

    private void show(int next, String say, boolean newScreen) {
        boolean fresh = newScreen || next != screen;
        screen = next;
        message = say;
        render();
        root.refresh(fresh);
        if (fresh) scroll.scrollTo(0, 0);
        announce(say);
    }

    private void render() {
        list.removeAllViews();
        root.items.clear();
        if (screen == MENU) buildMenu();
        else if (screen == GAME) buildGame();
        else if (screen == SETTINGS) buildSettings();
        else if (screen == HELP) buildHelp();
        else if (screen == BLUETOOTH) buildBluetooth();
        else if (screen == FLYING) buildFlying();
        else buildTalkback();
    }

    private void toMenu() {
        path.clear();
        show(MENU, tr("Меню.", "Menyu."), true);
    }

    private void back() {
        button(tr("Назад", "Orqaga"), this::toMenu);
    }

    private void buildTalkback() {
        title(tr("Отключите TalkBack", "TalkBackni o'chiring"));
        String text = tr("Рекомендуется отключить TalkBack или Jieshuo: в игре есть свой скринридер.",
                "TalkBack yoki Jieshuoni o'chirish tavsiya etiladi: o'yinning o'z skrinrideri bor.");
        button(text, () -> announce(text));
        button(tr("Открыть специальные возможности", "Maxsus imkoniyatlarni ochish"), () -> {
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (RuntimeException e) {
                announce(tr("Не удалось открыть.", "Ochib bo'lmadi."));
            }
        });
        button(tr("Продолжить с TalkBack", "TalkBack bilan davom etish"), () -> {
            talkbackAccepted = true;
            toMenu();
        });
        button(languageLabel(), () -> {
            switchLanguage();
            show(TALKBACK, tr("Русский язык.", "O'zbek tili."), false);
        });
    }

    private void buildMenu() {
        title(tr("Шашки", "Shashka"));
        if (game != null && game.winner == 0) {
            button(tr("Продолжить игру", "O'yinni davom ettirish"), () -> {
                show(GAME, turnText(), true);
                computerIfNeeded("");
            });
        }
        button(tr("Новая игра с телефоном", "Telefon bilan yangi o'yin"), () -> start(false));
        button(tr("Новая игра вдвоём", "Ikki kishilik yangi o'yin"), () -> start(true));
        button(tr("Летающие шашки (Жеребьёвка IDF)", "Uchar shashka (IDF qur'a)"),
                () -> show(FLYING, tr("Летающие шашки. Перед партией выпадает карточка IDF.",
                        "Uchar shashka. O'yin oldidan IDF kartochkasi tushadi."), true));
        button(tr("Игра по Bluetooth", "Bluetooth orqali o'yin"),
                () -> show(BLUETOOTH, tr("Игра по Bluetooth.", "Bluetooth orqali o'yin."), true));
        button(tr("Настройки", "Sozlamalar"), () -> show(SETTINGS, tr("Настройки.", "Sozlamalar."), true));
        button(tr("Помощь", "Yordam"), () -> show(HELP, tr("Помощь.", "Yordam."), true));
        button(tr("Выход", "Chiqish"), this::finish);
        String developer = tr("Разработчик: Карнод", "Dasturchi: Карнод");
        button(developer, () -> announce(developer));
    }

    private boolean twoPlayers() {
        return prefs.getBoolean("two", false);
    }

    private int human() {
        if (link != null) return btColor;
        return prefs.getInt("human", Game.WHITE);
    }

    private void buildGame() {
        back();
        String status = game.winner != 0 ? resultText() : turnText();
        button(status, () -> announce(message.isEmpty() ? status : message));
        if (game.card > 0) {
            String label = tr("Карточка ", "Kartochka ") + game.card + ", " + Cards.label(game.card);
            button(label, () -> announce(cardText()));
        }
        board.setFlipped(!twoPlayers() && human() == Game.BLACK);
        updateBoard();
        add(board);
        for (int i = 0; i < 64; i++) root.items.add(board.cells[board.squareAt(i)]);
        button(tr("Возможные ходы", "Mumkin bo'lgan yurishlar"), () -> announce(movesText()));
        button(tr("Расположение шашек", "Donalar joylashuvi"), () -> announce(positionText()));
        button(tr("Отменить ход", "Yurishni qaytarish"), this::undo);
        if (!path.isEmpty()) {
            button(tr("Отменить выбор", "Tanlovni bekor qilish"), () -> {
                path.clear();
                show(GAME, tr("Выбор отменён.", "Tanlov bekor qilindi."), false);
            });
        }
        if (game.winner != 0 && game.card > 0 && prefs.getInt("stage", 0) == 1) {
            button(tr("Вторая партия с этой карточкой, смена цвета", "Shu kartochka bilan ikkinchi o'yin, rang almashadi"),
                    () -> begin(twoPlayers(), game.card, true));
        }
        if (game.winner != 0) button(tr("Новая игра", "Yangi o'yin"), () -> start(twoPlayers()));
    }

    /** Moves that start with the squares chosen so far. */
    private List<Game.Move> matching(List<Integer> chosen) {
        List<Game.Move> result = new ArrayList<>();
        for (Game.Move m : game.moves()) {
            boolean ok = m.path.length >= chosen.size();
            for (int i = 0; ok && i < chosen.size(); i++) ok = m.path[i] == chosen.get(i);
            if (ok) result.add(m);
        }
        return result;
    }

    private boolean bt() {
        return link != null;
    }

    private boolean humanTurn() {
        return game.winner == 0 && !thinking && (twoPlayers() || game.turn == human());
    }

    private void updateBoard() {
        int[] shown = game.board.clone();
        boolean[] target = new boolean[64], movable = new boolean[64], doomed = new boolean[64], last = new boolean[64];
        if (humanTurn()) {
            for (Game.Move m : game.moves()) movable[m.from()] = path.isEmpty();
            if (!path.isEmpty()) {
                List<Game.Move> moves = matching(path);
                for (Game.Move m : moves) target[m.path[path.size()]] = true;
                if (path.size() > 1) {
                    // Show a capture that is only partly entered.
                    int from = path.get(0), at = path.get(path.size() - 1);
                    int piece = shown[from];
                    for (int square : path) if (square / 8 == (piece > 0 ? 7 : 0)) piece = piece > 0 ? 2 : -2;
                    shown[from] = 0;
                    shown[at] = piece;
                    for (int i = 0; i < path.size() - 1; i++) doomed[moves.get(0).captured[i]] = true;
                }
            }
        }
        if (!game.history.isEmpty()) {
            for (int square : game.history.get(game.history.size() - 1).path) last[square] = true;
        }
        int chosen = path.isEmpty() ? -1 : path.get(path.size() - 1);
        for (CellView cell : board.cells) {
            int s = cell.square;
            cell.set(shown[s], s == chosen, target[s], movable[s], doomed[s], last[s]);
            String text = square(s) + ", ";
            if (!Game.dark(s)) text += tr("светлое поле", "och katak");
            else if (shown[s] == 0) text += tr("пусто", "bo'sh");
            else text += pieceName(shown[s]);
            if (s == chosen) text += tr(", выбрана", ", tanlangan");
            if (target[s]) text += tr(", можно ходить сюда", ", bu yerga yurish mumkin");
            if (movable[s]) text += tr(", может ходить", ", yura oladi");
            if (doomed[s]) text += tr(", побита", ", urilgan");
            cell.setContentDescription(text);
        }
    }

    private void tap(int square) {
        if (!root.active && !systemReaderOn()) return;
        if (!humanTurn()) {
            announce(game.winner != 0 ? resultText() : bt() ? tr("Подождите, ходит соперник.", "Kuting, raqib yurmoqda.")
                    : tr("Подождите, ходит телефон.", "Kuting, telefon yurmoqda."));
            return;
        }
        if (!path.isEmpty()) {
            List<Integer> next = new ArrayList<>(path);
            next.add(square);
            List<Game.Move> moves = matching(next);
            if (!moves.isEmpty()) {
                path.add(square);
                if (moves.get(0).path.length == path.size()) {
                    finishMove(moves.get(0));
                } else {
                    sound(captureSound);
                    show(GAME, square(square) + ". " + tr("Бейте дальше: ", "Urishni davom ettiring: ")
                            + targets(), false);
                }
                return;
            }
            if (path.size() > 1) {
                buzz(150);
                announce(tr("Сюда нельзя. Бейте дальше: ", "Bu yerga mumkin emas. Davom eting: ") + targets());
                return;
            }
        }
        if (!path.isEmpty() && path.get(0) == square) {
            path.clear();
            show(GAME, tr("Выбор отменён.", "Tanlov bekor qilindi."), false);
            return;
        }
        List<Integer> start = new ArrayList<>(Arrays.asList(square));
        if (!matching(start).isEmpty()) {
            path.clear();
            path.add(square);
            show(GAME, tr("Выбрано ", "Tanlandi: ") + square(square) + ". " + tr("Ходы: ", "Yurishlar: ") + targets(), false);
            return;
        }
        buzz(150);
        String why;
        if (game.board[square] * game.turn > 0) {
            List<Game.Move> all = game.moves();
            why = !all.isEmpty() && all.get(0).captured.length > 0
                    ? tr("Нужно бить. ", "Urish majburiy. ") + movesText()
                    : tr("Этой шашке некуда ходить.", "Bu dona yura olmaydi.");
        } else {
            why = path.isEmpty() ? tr("Выберите свою шашку.", "O'z donangizni tanlang.")
                    : tr("Сюда нельзя. Ходы: ", "Bu yerga mumkin emas. Yurishlar: ") + targets();
        }
        announce(why);
    }

    private String targets() {
        StringBuilder text = new StringBuilder();
        List<Integer> seen = new ArrayList<>();
        for (Game.Move m : matching(path)) {
            int to = m.path[path.size()];
            if (seen.contains(to)) continue;
            seen.add(to);
            text.append(square(to)).append(". ");
        }
        return text.toString();
    }

    private void start(boolean two) {
        begin(two, 0, false);
    }

    /** Starts a game, from a card of the IDF draw table if number is not 0. */
    private void begin(boolean two, int number, boolean second) {
        closeLink();
        generation++;
        thinking = false;
        int color = second ? -prefs.getInt("human", Game.WHITE) : prefs.getInt("color", Game.WHITE);
        boolean micro = number > 0 && prefs.getBoolean("micro", true);
        prefs.edit().putBoolean("two", two).putInt("human", color).putInt("stage", micro ? (second ? 2 : 1) : 0).apply();
        game = number > 0 ? new Game(number) : new Game();
        path.clear();
        save();
        String text = tr("Новая игра. ", "Yangi o'yin. ");
        if (number > 0) text += cardText() + " ";
        if (!two) text += color == Game.WHITE ? tr("Вы играете белыми. ", "Siz oqlar bilan o'ynaysiz. ")
                : tr("Вы играете чёрными. ", "Siz qoralar bilan o'ynaysiz. ");
        else if (second) text += tr("Поменяйтесь местами. ", "O'rinlarni almashtiring. ");
        show(GAME, text + turnText(), true);
        computerIfNeeded(text);
    }

    private void drawCard(boolean two) {
        begin(two, 1 + random.nextInt(Cards.COUNT), false);
    }

    /** Says which card fell and what it puts on the board. */
    private String cardText() {
        StringBuilder text = new StringBuilder(tr("Жеребьёвка. Карточка номер ", "Qur'a. Kartochka raqami ")).append(game.card)
                .append(", ").append(Cards.label(game.card)).append(". ");
        if (game.baseMoves > 0) {
            text.append(tr("Начальные ходы. ", "Boshlang'ich yurishlar. "));
            for (int i = 0; i < game.baseMoves; i++) {
                text.append(i % 2 == 0 ? tr("Белые: ", "Oqlar: ") : tr("Чёрные: ", "Qoralar: ")).append(moveText(game.history.get(i)));
            }
        } else {
            text.append(tr("Расстановка. ", "Joylashuv. "));
            boolean white = false, black = false;
            for (int[] m : game.placed) {
                if (m[0] == Game.WHITE) white = true;
                else black = true;
                text.append(m[0] == Game.WHITE ? tr("Белая шашка с ", "Oq dona ") : tr("Чёрная шашка с ", "Qora dona "))
                        .append(square(m[1])).append(tr(" на ", " dan ")).append(square(m[2]))
                        .append(tr(". ", " ga ko'chirildi. "));
            }
            if (!white) text.append(tr("Белые без перестановки. ", "Oqlarda ko'chirish yo'q. "));
            if (!black) text.append(tr("Чёрные без перестановки. ", "Qoralarda ko'chirish yo'q. "));
        }
        return text.toString();
    }

    private void buildFlying() {
        back();
        String rules = tr("Русские шашки: дамка летающая, простая шашка бьёт вперёд и назад, бить обязательно. Перед партией выпадает одна из 780 карточек IDF.",
                "Rus shashkasi: damka uchar, oddiy dona oldinga va orqaga uradi, urish majburiy. O'yin oldidan IDFning 780 ta kartochkasidan biri tushadi.");
        button(rules, () -> announce(rules));
        button(tr("Играть с телефоном", "Telefon bilan o'ynash"), () -> drawCard(false));
        button(tr("Играть вдвоём", "Ikki kishi o'ynash"), () -> drawCard(true));
        boolean micro = prefs.getBoolean("micro", true);
        button(tr("Микроматч, две партии со сменой цвета: ", "Mikromatch, ranglar almashadigan ikki o'yin: ")
                + (micro ? tr("включён", "yoqilgan") : tr("выключен", "o'chirilgan")), () -> {
            prefs.edit().putBoolean("micro", !micro).apply();
            show(FLYING, !micro ? tr("Микроматч включён.", "Mikromatch yoqildi.") : tr("Микроматч выключен.", "Mikromatch o'chirildi."), false);
        });
    }

    private void save() {
        if (bt()) return;
        prefs.edit().putString("game", game.save()).apply();
    }

    private void finishMove(Game.Move move) {
        String who = twoPlayers() ? sideName(game.turn) : tr("Вы", "Siz");
        if (bt()) link.send("M " + move.encode());
        String text = who + ": " + moveText(move);
        path.clear();
        play(move);
        if (game.winner != 0) text += resultText();
        else if (twoPlayers()) text += turnText();
        show(GAME, text, false);
        computerIfNeeded(text);
    }

    private void play(Game.Move move) {
        game.play(move);
        save();
        sound(move.captured.length > 0 ? captureSound : moveSound);
        if (game.winner != 0) {
            buzz(500);
            handler.postDelayed(() -> sound(winSound), 500);
        } else {
            buzz(60);
        }
    }

    private void computerIfNeeded(String before) {
        if (bt() || screen != GAME || game == null || game.winner != 0 || twoPlayers() || game.turn == human() || thinking) {
            return;
        }
        thinking = true;
        updateBoard();
        final int id = ++generation;
        final int[] position = game.board.clone();
        final int side = game.turn, level = prefs.getInt("level", 1);
        new Thread(() -> {
            Game.Move move = Game.choose(position, side, level, random);
            // Give the player time to hear their own move.
            handler.postDelayed(() -> {
                if (id != generation || move == null) return;
                thinking = false;
                if (screen != GAME) return;
                play(move);
                String text = before + tr("Соперник: ", "Raqib: ") + moveText(move)
                        + (game.winner != 0 ? resultText() : tr("Ваш ход.", "Sizning navbatingiz."));
                show(GAME, text, false);
            }, 1500);
        }).start();
    }

    private void undo() {
        if (bt()) {
            announce(tr("В игре по Bluetooth отмена недоступна.", "Bluetooth o'yinida qaytarish yo'q."));
            return;
        }
        if (game.history.size() <= game.baseMoves) {
            announce(tr("Отменять нечего.", "Qaytaradigan yurish yo'q."));
            return;
        }
        generation++;
        thinking = false;
        path.clear();
        String saved = game.save();
        int drop = 1;
        Game previous = Game.load(saved, drop);
        // Against the phone, go back to the player's own turn.
        while (!twoPlayers() && previous.turn != human() && previous.history.size() > previous.baseMoves) {
            previous = Game.load(saved, ++drop);
        }
        game = previous;
        save();
        show(GAME, tr("Ход отменён. ", "Yurish qaytarildi. ") + turnText(), false);
        computerIfNeeded("");
    }

    // ---------- texts ----------

    private String square(int s) {
        String[] ru = {"а", "бэ", "цэ", "дэ", "е", "эф", "жэ", "аш"};
        String[] uz = {"a", "be", "se", "de", "e", "ef", "je", "xa"};
        return (lang == RU ? ru : uz)[s % 8] + " " + (s / 8 + 1);
    }

    private String sideName(int side) {
        return side == Game.WHITE ? tr("Белые", "Oqlar") : tr("Чёрные", "Qoralar");
    }

    private String pieceName(int piece) {
        if (piece == 1) return tr("белая шашка", "oq dona");
        if (piece == 2) return tr("белая дамка", "oq damka");
        if (piece == -1) return tr("чёрная шашка", "qora dona");
        return tr("чёрная дамка", "qora damka");
    }

    private String turnText() {
        if (thinking) return tr("Ходит телефон.", "Telefon yurmoqda.");
        if (bt() && game.winner == 0) {
            return game.turn == btColor ? tr("Ваш ход.", "Sizning navbatingiz.")
                    : tr("Ходит соперник.", "Raqib yurmoqda.");
        }
        return (game.turn == Game.WHITE ? tr("Ход белых.", "Oqlar yuradi.") : tr("Ход чёрных.", "Qoralar yuradi."));
    }

    private String resultText() {
        if (game.winner == Game.DRAW) return tr("Ничья. ", "Durang. ");
        if (!twoPlayers()) {
            return game.winner == human() ? tr("Вы победили! ", "Siz yutdingiz! ")
                    : bt() ? tr("Победил соперник. ", "Raqib yutdi. ") : tr("Победил телефон. ", "Telefon yutdi. ");
        }
        return game.winner == Game.WHITE ? tr("Победили белые! ", "Oqlar yutdi! ") : tr("Победили чёрные! ", "Qoralar yutdi! ");
    }

    /** Describes a move that has just been chosen. */
    private String moveText(Game.Move m) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < m.path.length; i++) text.append(i == 0 ? "" : " — ").append(square(m.path[i]));
        if (m.captured.length > 0) {
            text.append(tr(", взято: ", ", urildi: "));
            for (int i = 0; i < m.captured.length; i++) {
                text.append(i == 0 ? "" : ", ").append(square(m.captured[i]));
            }
        }
        return text.append(". ").toString();
    }

    private String movesText() {
        if (!humanTurn()) return game.winner != 0 ? resultText() : turnText();
        List<Game.Move> moves = game.moves();
        StringBuilder text = new StringBuilder(moves.get(0).captured.length > 0
                ? tr("Обязательно бить. ", "Urish majburiy. ") : tr("Возможные ходы. ", "Mumkin bo'lgan yurishlar. "));
        for (Game.Move m : moves) {
            for (int i = 0; i < m.path.length; i++) text.append(i == 0 ? "" : " — ").append(square(m.path[i]));
            text.append(". ");
        }
        return text.toString();
    }

    private String positionText() {
        StringBuilder text = new StringBuilder();
        for (int piece : new int[]{2, 1, -2, -1}) {
            StringBuilder squares = new StringBuilder();
            for (int i = 0; i < 64; i++) if (game.board[i] == piece) squares.append(square(i)).append(", ");
            if (squares.length() == 0) continue;
            String name = piece == 2 ? tr("Белые дамки", "Oq damkalar") : piece == 1 ? tr("Белые шашки", "Oq donalar")
                    : piece == -2 ? tr("Чёрные дамки", "Qora damkalar") : tr("Чёрные шашки", "Qora donalar");
            text.append(name).append(": ").append(squares, 0, squares.length() - 2).append(". ");
        }
        return text.toString();
    }

    // ---------- bluetooth ----------

    private void closeLink() {
        if (link != null) link.close();
        link = null;
    }

    private BluetoothAdapter adapter() {
        return BluetoothAdapter.getDefaultAdapter();
    }

    /** Runs the action once the Bluetooth permission is granted (needed on Android 12 and later). */
    private void withPermission(Runnable action) {
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                || android.os.Build.VERSION.SDK_INT < 31) {
            action.run();
        } else {
            afterPermission = action;
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 7);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        Runnable action = afterPermission;
        afterPermission = null;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED && action != null) action.run();
        else announce(tr("Без разрешения Bluetooth игра невозможна.", "Bluetooth ruxsatisiz o'yin mumkin emas."));
    }

    private void buildBluetooth() {
        back();
        String help = tr("Сначала соедините два телефона в настройках Bluetooth. Один создаёт игру и играет белыми, другой подключается и играет чёрными.",
                "Avval ikkala telefonni Bluetooth sozlamalarida juftlang. Biri o'yin yaratadi va oq bilan o'ynaydi, ikkinchisi ulanadi va qora bilan o'ynaydi.");
        button(help, () -> announce(help));
        if (!btStatus.isEmpty()) button(btStatus, () -> announce(btStatus));
        button(tr("Настройки Bluetooth", "Bluetooth sozlamalari"), () -> {
            try {
                startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
            } catch (RuntimeException e) {
                announce(tr("Не удалось открыть.", "Ochib bo'lmadi."));
            }
        });
        button(tr("Создать игру и ждать соперника", "O'yin yaratish va raqibni kutish"),
                () -> withPermission(this::hostGame));
        button(tr("Подключиться к другу:", "Do'stga ulanish:"), () -> announce(
                tr("Выберите телефон из списка ниже.", "Quyidagi ro'yxatdan telefonni tanlang.")));
        BluetoothAdapter adapter = adapter();
        if (adapter == null) {
            String none = tr("Bluetooth на этом телефоне нет.", "Bu telefonda Bluetooth yo'q.");
            button(none, () -> announce(none));
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= 31
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            button(tr("Разрешить Bluetooth", "Bluetoothga ruxsat berish"), () -> withPermission(() ->
                    show(BLUETOOTH, tr("Разрешено.", "Ruxsat berildi."), false)));
            return;
        }
        try {
            Set<BluetoothDevice> paired = adapter.getBondedDevices();
            if (paired == null || paired.isEmpty()) {
                String none = tr("Соединённых телефонов нет. Откройте настройки Bluetooth.",
                        "Juftlangan telefon yo'q. Bluetooth sozlamalarini oching.");
                button(none, () -> announce(none));
            } else {
                for (BluetoothDevice device : paired) {
                    String name = device.getName() == null ? device.getAddress() : device.getName();
                    button(name, () -> joinGame(device));
                }
            }
        } catch (SecurityException e) {
            announce(tr("Нет разрешения Bluetooth.", "Bluetooth ruxsati yo'q."));
        }
    }

    private BtLink.Listener linkListener(final BtLink mine) {
        return new BtLink.Listener() {
            @Override
            public void onConnected(boolean host) {
                runOnUiThread(() -> {
                    if (link != mine) return;
                    btColor = host ? Game.WHITE : Game.BLACK;
                    game = new Game();
                    path.clear();
                    thinking = false;
                    generation++;
                    String text = tr("Соединено. ", "Ulandi. ") + (host
                            ? tr("Вы играете белыми, ваш ход. ", "Siz oqlar bilan o'ynaysiz, sizning navbatingiz. ")
                            : tr("Вы играете чёрными, ходит соперник. ", "Siz qoralar bilan o'ynaysiz, raqib yuradi. "));
                    show(GAME, text, true);
                });
            }

            @Override
            public void onLine(String line) {
                runOnUiThread(() -> {
                    if (link != mine || game == null || !line.startsWith("M ")) return;
                    Game.Move found = null;
                    for (Game.Move m : game.moves()) if (m.encode().equals(line.substring(2))) found = m;
                    if (found == null || game.turn == btColor) return;
                    play(found);
                    String text = tr("Соперник: ", "Raqib: ") + moveText(found)
                            + (game.winner != 0 ? resultText() : tr("Ваш ход.", "Sizning navbatingiz."));
                    path.clear();
                    if (screen == GAME) show(GAME, text, false);
                    else announce(text);
                });
            }

            @Override
            public void onClosed(boolean wasConnected) {
                runOnUiThread(() -> {
                    if (link != mine) return;
                    link = null;
                    path.clear();
                    game = null;
                    btStatus = "";
                    String text = wasConnected ? tr("Соперник отключился.", "Raqib uzildi.")
                            : tr("Не удалось соединиться.", "Ulanib bo'lmadi.");
                    if (screen == GAME || screen == BLUETOOTH) show(screen == GAME ? MENU : BLUETOOTH, text, true);
                    else announce(text);
                });
            }
        };
    }

    private void hostGame() {
        BluetoothAdapter adapter = adapter();
        if (adapter == null || !adapter.isEnabled()) {
            announce(tr("Включите Bluetooth.", "Bluetoothni yoqing."));
            return;
        }
        closeLink();
        final BtLink[] holder = new BtLink[1];
        holder[0] = new BtLink(new BtLink.Listener() {
            @Override public void onConnected(boolean host) { linkListener(holder[0]).onConnected(host); }
            @Override public void onLine(String line) { linkListener(holder[0]).onLine(line); }
            @Override public void onClosed(boolean was) { linkListener(holder[0]).onClosed(was); }
        });
        link = holder[0];
        if (!link.host(adapter)) {
            link = null;
            announce(tr("Не удалось начать ожидание.", "Kutishni boshlab bo'lmadi."));
            return;
        }
        btStatus = tr("Ожидание соперника. Пусть он выберет ваш телефон в списке.",
                "Raqib kutilmoqda. U ro'yxatdan sizning telefoningizni tanlasin.");
        show(BLUETOOTH, btStatus, false);
    }

    private void joinGame(BluetoothDevice device) {
        BluetoothAdapter adapter = adapter();
        if (adapter == null || !adapter.isEnabled()) {
            announce(tr("Включите Bluetooth.", "Bluetoothni yoqing."));
            return;
        }
        closeLink();
        final BtLink[] holder = new BtLink[1];
        holder[0] = new BtLink(new BtLink.Listener() {
            @Override public void onConnected(boolean host) { linkListener(holder[0]).onConnected(host); }
            @Override public void onLine(String line) { linkListener(holder[0]).onLine(line); }
            @Override public void onClosed(boolean was) { linkListener(holder[0]).onClosed(was); }
        });
        link = holder[0];
        link.connect(adapter, device);
        btStatus = tr("Соединяюсь. Другой телефон должен ждать соперника.", "Ulanmoqda. Ikkinchi telefon kutayotgan bo'lishi kerak.");
        show(BLUETOOTH, btStatus, false);
    }

    // ---------- settings and help ----------

    private String languageLabel() {
        return tr("Язык: русский", "Til: o'zbek");
    }

    private void switchLanguage() {
        lang = 1 - lang;
        prefs.edit().putInt("lang", lang).apply();
    }

    private void buildSettings() {
        back();
        button(languageLabel(), () -> {
            switchLanguage();
            show(SETTINGS, tr("Русский язык.", "O'zbek tili."), false);
        });
        voiceButtons(RU);
        voiceButtons(UZ);
        float rate = RATES[prefs.getInt("rate", 1)];
        button(tr("Скорость речи: ", "Nutq tezligi: ") + rate, () -> {
            prefs.edit().putInt("rate", (prefs.getInt("rate", 1) + 1) % RATES.length).apply();
            configureSpeaker(RU);
            configureSpeaker(UZ);
            show(SETTINGS, tr("Скорость: ", "Tezlik: ") + RATES[prefs.getInt("rate", 1)], false);
        });
        String[] levels = {tr("лёгкий", "oson"), tr("средний", "o'rta"), tr("сильный", "kuchli")};
        button(tr("Уровень телефона: ", "Telefon darajasi: ") + levels[prefs.getInt("level", 1)], () -> {
            int level = (prefs.getInt("level", 1) + 1) % 3;
            prefs.edit().putInt("level", level).apply();
            show(SETTINGS, levels[level], false);
        });
        boolean white = prefs.getInt("color", Game.WHITE) == Game.WHITE;
        button(tr("Мой цвет: ", "Mening rangim: ") + (white ? tr("белые", "oq") : tr("чёрные", "qora")), () -> {
            int color = -prefs.getInt("color", Game.WHITE);
            prefs.edit().putInt("color", color).apply();
            show(SETTINGS, tr("Подействует с новой игры: ", "Yangi o'yindan boshlab: ") + sideName(color), false);
        });
        toggle("sound", tr("Звуки: ", "Tovushlar: "));
        toggle("vibration", tr("Вибрация: ", "Tebranish: "));
        button(tr("Настройки речи телефона", "Telefonning nutq sozlamalari"), () -> {
            try {
                startActivity(new Intent("com.android.settings.TTS_SETTINGS"));
            } catch (RuntimeException e) {
                announce(tr("Не удалось открыть.", "Ochib bo'lmadi."));
            }
        });
    }

    private void toggle(String key, String label) {
        boolean on = prefs.getBoolean(key, true);
        button(label + (on ? tr("включено", "yoqilgan") : tr("выключено", "o'chirilgan")), () -> {
            prefs.edit().putBoolean(key, !on).apply();
            show(SETTINGS, label + (!on ? tr("включено", "yoqilgan") : tr("выключено", "o'chirilgan")), false);
        });
    }

    /** Says a sample with the voice of language l, whatever the current language is. */
    private void sample(int l, String intro) {
        message = intro;
        render();
        root.refresh(false);
        String text = l == RU ? "Это голос для русского языка. Шашка цэ 3." : "Bu o'zbek tili uchun ovoz. Dona se 3.";
        if (systemReaderOn()) announce(intro);
        else handler.postDelayed(() -> speaker.say(l, text), 700);
    }

    private void voiceButtons(int l) {
        String language = l == RU ? tr("русского языка", "rus tili") : tr("узбекского языка", "o'zbek tili");
        List<TextToSpeech.EngineInfo> engines = speaker.engines();
        String engine = prefs.getString("engine" + l, "");
        String engineName = tr("по умолчанию", "standart");
        int engineAt = -1;
        for (int i = 0; i < engines.size(); i++) {
            if (engines.get(i).name.equals(engine)) {
                engineAt = i;
                engineName = engines.get(i).label;
            }
        }
        final int currentEngine = engineAt;
        String engineLabel = l == RU ? tr("Синтезатор " + language, "Sintezator, " + language)
                : tr("Синтезатор " + language, "Sintezator, " + language);
        button(engineLabel + ": " + engineName, () -> {
            List<TextToSpeech.EngineInfo> now = speaker.engines();
            if (now.isEmpty()) {
                announce(tr("Синтезаторы не найдены.", "Sintezator topilmadi."));
                return;
            }
            TextToSpeech.EngineInfo next = now.get((currentEngine + 1) % now.size());
            prefs.edit().putString("engine" + l, next.name).remove("voice" + l).apply();
            configureSpeaker(l);
            announce(next.label);
            // The new engine needs a moment to start before its voices are known.
            handler.postDelayed(() -> {
                if (screen == SETTINGS) sample(l, next.label);
            }, 1200);
        });

        List<Voice> voices = speaker.voices(l);
        String voice = prefs.getString("voice" + l, "");
        int at = -1;
        for (int i = 0; i < voices.size(); i++) if (voices.get(i).getName().equals(voice)) at = i;
        final int index = at;
        String current = at < 0 ? tr("по умолчанию", "standart") : (at + 1) + ", " + voice;
        button(tr("Голос " + language, "Ovoz, " + language) + ": " + current, () -> {
            List<Voice> now = speaker.voices(l);
            if (now.isEmpty()) {
                announce(tr("Голоса не найдены. Откройте настройки речи телефона.",
                        "Ovozlar topilmadi. Telefonning nutq sozlamalarini oching."));
                return;
            }
            int chosen = (index + 1) % now.size();
            prefs.edit().putString("voice" + l, now.get(chosen).getName()).apply();
            configureSpeaker(l);
            sample(l, tr("Голос ", "Ovoz ") + (chosen + 1));
        });
    }

    private void buildHelp() {
        back();
        String[] lines = {
                tr("Коснитесь или ведите пальцем: читается то, что под пальцем.",
                        "Bosing yoki barmoqni yuriting: barmoq ostidagi narsa o'qiladi."),
                tr("Двойное касание: выбрать.", "Ikki marta bosish: tanlash."),
                tr("Проведите вправо или влево: следующий или предыдущий пункт.",
                        "O'ngga yoki chapga suring: keyingi yoki oldingi bo'lim."),
                tr("Проведите вверх или вниз: на доске переход на ряд выше или ниже.",
                        "Yuqoriga yoki pastga suring: doskada bir qator yuqori yoki past."),
                tr("Коснитесь двумя пальцами: замолчать.", "Ikki barmoq bilan bosing: ovoz to'xtaydi."),
                tr("Ход: дважды нажмите свою шашку, затем поле, куда идти.",
                        "Yurish: o'z donangizni, keyin boradigan katakni ikki marta bosing."),
                tr("Русские шашки: бить обязательно, простая шашка бьёт и назад.",
                        "Rus shashkasi: urish majburiy, oddiy dona orqaga ham uradi."),
                tr("Дамка ходит по всей диагонали. Побеждает тот, после чьего хода сопернику нечем ходить.",
                        "Damka butun diagonal bo'ylab yuradi. Raqibi yura olmay qolgan o'yinchi yutadi.")};
        for (String line : lines) button(line, () -> announce(line));
    }

    // ---------- sound and vibration ----------

    private void sound(int id) {
        if (prefs.getBoolean("sound", true)) sounds.play(id, 0.8f, 0.8f, 1, 0, 1f);
    }

    @SuppressWarnings("deprecation")
    private void buzz(int millis) {
        if (!prefs.getBoolean("vibration", true)) return;
        Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (v != null && v.hasVibrator()) v.vibrate(VibrationEffect.createOneShot(millis, VibrationEffect.DEFAULT_AMPLITUDE));
    }
}
