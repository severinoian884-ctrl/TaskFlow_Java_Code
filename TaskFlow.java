import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

class Task {
    String name, desc, priority;
    LocalDate due;
    boolean done, reminded;
}

/** Stores accounts (salted + hashed passwords) in a file in the user's home folder. */
class AccountStore {
    private static final int ITERATIONS = 65_536;
    private final Path file = Paths.get(System.getProperty("user.home"), ".taskflow_accounts");
    private final Map<String, String[]> accounts = new HashMap<>();   // username -> {salt, hash}
    private final SecureRandom random = new SecureRandom();

    AccountStore() { load(); }

    boolean exists(String username) { return accounts.containsKey(username.toLowerCase()); }

    /** @return null on success, otherwise an error message. */
    String create(String username, String password) {
        String u = username.toLowerCase();
        if (accounts.containsKey(u)) return "That username is already taken.";
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        accounts.put(u, new String[]{b64(salt), b64(hash(password, salt))});
        try {
            save();
        } catch (IOException e) {
            accounts.remove(u);
            return "Could not save the account: " + e.getMessage();
        }
        return null;
    }

    boolean verify(String username, String password) {
        String[] rec = accounts.get(username.toLowerCase());
        if (rec == null) return false;
        byte[] expected = Base64.getDecoder().decode(rec[1]);
        byte[] actual = hash(password, Base64.getDecoder().decode(rec[0]));
        return MessageDigest.isEqual(expected, actual);
    }

    private static byte[] hash(String password, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String b64(byte[] b) { return Base64.getEncoder().encodeToString(b); }

    private void load() {
        if (!Files.exists(file)) return;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String[] p = line.split(":");
                if (p.length == 3) accounts.put(p[0], new String[]{p[1], p[2]});
            }
        } catch (IOException ignored) { }
    }

    private void save() throws IOException {
        List<String> lines = new ArrayList<>();
        for (Map.Entry<String, String[]> e : accounts.entrySet())
            lines.add(e.getKey() + ":" + e.getValue()[0] + ":" + e.getValue()[1]);
        Files.write(file, lines, StandardCharsets.UTF_8);
    }
}

public class TaskFlow extends JFrame {
    static final Color HIGH = new Color(231, 76, 60);   // red
    static final Color MID  = new Color(241, 196, 15);  // yellow
    static final Color LOW  = new Color(46, 204, 113);  // green
    static final Color NAVY = new Color(20, 60, 90);

    final AccountStore accounts = new AccountStore();
    final Map<String, List<Task>> userTasks = new HashMap<>();   // each account has its own tasks
    List<Task> tasks = new ArrayList<>();
    String currentUser;

    final CardLayout rootCards = new CardLayout(), cards = new CardLayout();
    final JPanel root = new JPanel(rootCards), content = new JPanel(cards);
    final JPanel pendingList = listPanel(), doneList = listPanel();
    final JLabel userLabel = new JLabel(" ", SwingConstants.CENTER);

    final JTextField fName = new JTextField(), fDue = new JTextField();
    final JTextArea fDesc = new JTextArea(5, 20);
    final JComboBox<String> fPri = new JComboBox<>(new String[]{"High", "Mid", "Low"});
    final JButton btnDone = new JButton("Mark Completed"), btnDelete = new JButton("Delete");

    Task selected;          // null = adding a new task
    boolean loggedIn;

    public TaskFlow() {
        setTitle("TaskFlow - Student Scheduler");
        setSize(1000, 650);
        setLocationRelativeTo(null);
        setDefaultCloseOperation(EXIT_ON_CLOSE);

        content.add(screen("Schedule", pendingList, true), "schedule");
        content.add(screen("Completed", doneList, false), "completed");
        content.add(buildForm(), "form");

        JPanel app = new JPanel(new BorderLayout());
        app.add(buildSidebar(), BorderLayout.WEST);
        app.add(content, BorderLayout.CENTER);

        root.add(buildLogin(), "login");
        root.add(buildRegister(), "register");
        root.add(app, "app");
        add(root);

        // Check for upcoming deadlines every minute while logged in
        new javax.swing.Timer(60_000, e -> { if (loggedIn) checkReminders(); }).start();
        refresh();
    }

    // ---------- Screens ----------
    JPanel buildSidebar() {
        JPanel s = new JPanel();
        s.setLayout(new BoxLayout(s, BoxLayout.Y_AXIS));
        s.setPreferredSize(new Dimension(170, 0));
        s.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 0, 3, NAVY),
                BorderFactory.createEmptyBorder(15, 5, 15, 5)));
        userLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        userLabel.setFont(new Font("Arial", Font.BOLD, 13));
        s.add(userLabel);
        s.add(Box.createVerticalStrut(15));
        s.add(navButton("Schedule", e -> { refresh(); cards.show(content, "schedule"); }));
        s.add(navButton("Add Task", e -> openForm(null)));
        s.add(navButton("Completed", e -> { refresh(); cards.show(content, "completed"); }));
        s.add(Box.createVerticalGlue());
        s.add(navButton("Logout", e -> logout()));
        return s;
    }

    JButton navButton(String text, ActionListener a) {
        JButton b = new JButton(text);
        b.setMaximumSize(new Dimension(150, 35));
        b.setAlignmentX(Component.CENTER_ALIGNMENT);
        b.addActionListener(a);
        return b;
    }

    JPanel buildLogin() {
        JTextField user = new JTextField(15);
        JPasswordField pass = new JPasswordField(15);
        JButton login = new JButton("Login");
        JButton create = new JButton("Create Account");
        login.setBackground(NAVY);
        login.setForeground(Color.WHITE);

        ActionListener doLogin = e -> {
            String u = user.getText().trim();
            String p = new String(pass.getPassword());
            if (accounts.verify(u, p)) {
                user.setText(""); pass.setText("");
                login(u);
            } else {
                msg("Invalid username or password.");
            }
        };
        login.addActionListener(doLogin);
        pass.addActionListener(doLogin);
        create.addActionListener(e -> {
            user.setText(""); pass.setText("");
            rootCards.show(root, "register");
        });

        JPanel box = new JPanel(new GridLayout(0, 1, 0, 8));
        box.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(NAVY, 2),
                BorderFactory.createEmptyBorder(30, 30, 30, 30)));
        JLabel title = new JLabel("TaskFlow");
        title.setFont(new Font("Arial", Font.BOLD, 28));
        box.add(title);
        box.add(new JLabel("Username")); box.add(user);
        box.add(new JLabel("Password")); box.add(pass);
        box.add(login);
        box.add(new JLabel("Don't have an account?"));
        box.add(create);

        JPanel p = new JPanel(new GridBagLayout());
        p.add(box);
        return p;
    }

    JPanel buildRegister() {
        JTextField user = new JTextField(15);
        JPasswordField pass = new JPasswordField(15), confirm = new JPasswordField(15);
        JButton create = new JButton("Create Account");
        JButton back = new JButton("Back to Login");
        create.setBackground(NAVY);
        create.setForeground(Color.WHITE);

        Runnable clear = () -> { user.setText(""); pass.setText(""); confirm.setText(""); };

        ActionListener doCreate = e -> {
            String u = user.getText().trim();
            String p = new String(pass.getPassword());
            String c = new String(confirm.getPassword());
            if (!u.matches("[A-Za-z0-9_]{3,20}")) {
                msg("Username must be 3-20 characters: letters, numbers or underscore.");
                return;
            }
            if (p.length() < 6) { msg("Password must be at least 6 characters."); return; }
            if (!p.equals(c)) { msg("Passwords do not match."); return; }
            String error = accounts.create(u, p);
            if (error != null) { msg(error); return; }
            clear.run();
            msg("Account created! You can now log in.");
            rootCards.show(root, "login");
        };
        create.addActionListener(doCreate);
        confirm.addActionListener(doCreate);
        back.addActionListener(e -> { clear.run(); rootCards.show(root, "login"); });

        JPanel box = new JPanel(new GridLayout(0, 1, 0, 8));
        box.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(NAVY, 2),
                BorderFactory.createEmptyBorder(30, 30, 30, 30)));
        JLabel title = new JLabel("TaskFlow");
        title.setFont(new Font("Arial", Font.BOLD, 28));
        box.add(title);
        box.add(new JLabel("Create a new account"));
        box.add(new JLabel("Username")); box.add(user);
        box.add(new JLabel("Password")); box.add(pass);
        box.add(new JLabel("Confirm password")); box.add(confirm);
        box.add(create);
        box.add(back);

        JPanel p = new JPanel(new GridBagLayout());
        p.add(box);
        return p;
    }

    JPanel screen(String title, JPanel list, boolean legend) {
        JPanel top = new JPanel(new BorderLayout());
        top.setBorder(BorderFactory.createEmptyBorder(15, 15, 5, 15));
        JLabel l = new JLabel(title);
        l.setFont(new Font("Arial", Font.BOLD, 20));
        top.add(l, BorderLayout.WEST);
        if (legend) {
            JPanel lg = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
            lg.add(tag("High", HIGH)); lg.add(tag("Mid", MID)); lg.add(tag("Low", LOW));
            top.add(lg, BorderLayout.EAST);
        }
        JPanel p = new JPanel(new BorderLayout());
        p.add(top, BorderLayout.NORTH);
        p.add(new JScrollPane(list), BorderLayout.CENTER);
        return p;
    }

    JPanel buildForm() {
        fDesc.setLineWrap(true);
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(BorderFactory.createEmptyBorder(20, 40, 20, 40));
        p.add(titled(fName, "Task name"));
        p.add(Box.createVerticalStrut(10));
        p.add(titled(new JScrollPane(fDesc), "Description"));
        p.add(Box.createVerticalStrut(10));
        p.add(titled(fDue, "Due date (yyyy-MM-dd)"));
        p.add(Box.createVerticalStrut(10));
        p.add(titled(fPri, "Priority"));
        p.add(Box.createVerticalStrut(15));

        JButton save = new JButton("Save"), cancel = new JButton("Cancel");
        save.addActionListener(e -> save());
        cancel.addActionListener(e -> cards.show(content, "schedule"));
        btnDone.addActionListener(e -> { selected.done = !selected.done; backToList(); });
        btnDelete.addActionListener(e -> {
            if (JOptionPane.showConfirmDialog(this, "Delete " + selected.name + "?", "Confirm",
                    JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
                tasks.remove(selected);
                backToList();
            }
        });

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        buttons.add(save); buttons.add(btnDone); buttons.add(btnDelete); buttons.add(cancel);
        p.add(buttons);
        return p;
    }

    // ---------- Logic ----------
    void login(String username) {
        currentUser = username.toLowerCase();
        tasks = userTasks.computeIfAbsent(currentUser, k -> new ArrayList<>());
        selected = null;
        loggedIn = true;
        userLabel.setText("Hi, " + currentUser);
        refresh();
        cards.show(content, "schedule");
        rootCards.show(root, "app");
        SwingUtilities.invokeLater(this::checkReminders);
    }

    void logout() {
        loggedIn = false;
        currentUser = null;
        selected = null;
        tasks = new ArrayList<>();
        refresh();
        rootCards.show(root, "login");
    }

    void openForm(Task t) {
        selected = t;
        fName.setText(t == null ? "" : t.name);
        fDesc.setText(t == null ? "" : t.desc);
        fDue.setText(t == null ? LocalDate.now().toString() : t.due.toString());
        fPri.setSelectedItem(t == null ? "Mid" : t.priority);
        btnDone.setVisible(t != null);
        btnDelete.setVisible(t != null);
        if (t != null) btnDone.setText(t.done ? "Mark Pending" : "Mark Completed");
        cards.show(content, "form");
    }

    void save() {
        String name = fName.getText().trim();
        if (name.isEmpty()) { msg("Task name required!"); return; }
        LocalDate due;
        try {
            due = LocalDate.parse(fDue.getText().trim());
        } catch (DateTimeParseException ex) {
            msg("Use the due date format yyyy-MM-dd");
            return;
        }
        if (selected == null) { selected = new Task(); tasks.add(selected); }
        if (!due.equals(selected.due)) selected.reminded = false;  // re-arm reminder
        selected.name = name;
        selected.desc = fDesc.getText();
        selected.due = due;
        selected.priority = (String) fPri.getSelectedItem();
        backToList();
        checkReminders();
    }

    void backToList() { refresh(); cards.show(content, "schedule"); }

    void refresh() {
        tasks.sort(Comparator.comparing(t -> t.due));   // earliest deadline first
        pendingList.removeAll();
        doneList.removeAll();
        for (Task t : tasks) {
            JPanel target = t.done ? doneList : pendingList;
            target.add(row(t));
            target.add(Box.createVerticalStrut(6));
        }
        pendingList.revalidate(); pendingList.repaint();
        doneList.revalidate(); doneList.repaint();
    }

    void checkReminders() {
        StringBuilder sb = new StringBuilder();
        for (Task t : tasks) {
            if (t.done || t.reminded || daysLeft(t) > 2) continue;
            t.reminded = true;
            sb.append("• ").append(t.name).append(" - ").append(daysText(t)).append("\n");
        }
        if (sb.length() > 0)
            JOptionPane.showMessageDialog(this, "Due within 2 days:\n\n" + sb,
                    "Deadline Reminder", JOptionPane.WARNING_MESSAGE);
    }

    // ---------- Helpers ----------
    JLabel row(Task t) {
        JLabel l = new JLabel(t.name + "   |   Due: " + t.due + "  (" + daysText(t) + ")");
        l.setOpaque(true);
        l.setBackground(colorOf(t.priority));
        l.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        l.setMaximumSize(new Dimension(Integer.MAX_VALUE, 45));
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent e) { openForm(t); }
        });
        return l;
    }

    JLabel tag(String text, Color c) {
        JLabel l = new JLabel(" " + text + " ");
        l.setOpaque(true);
        l.setBackground(c);
        return l;
    }

    static JPanel listPanel() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(BorderFactory.createEmptyBorder(10, 15, 10, 15));
        return p;
    }

    static JComponent titled(JComponent c, String title) {
        c.setBorder(BorderFactory.createTitledBorder(title));
        return c;
    }

    static Color colorOf(String pri) {
        return pri.equals("High") ? HIGH : pri.equals("Mid") ? MID : LOW;
    }

    static long daysLeft(Task t) { return ChronoUnit.DAYS.between(LocalDate.now(), t.due); }

    static String daysText(Task t) {
        long d = daysLeft(t);
        return d < 0 ? "overdue" : d == 0 ? "today" : d == 1 ? "tomorrow" : "in " + d + " days";
    }

    void msg(String m) { JOptionPane.showMessageDialog(this, m); }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new TaskFlow().setVisible(true));
    }
}
