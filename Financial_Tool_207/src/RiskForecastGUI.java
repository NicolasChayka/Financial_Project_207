import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
public class RiskForecastGUI extends JFrame {

    private final JTextField tickerField = new JTextField("AAPL", 10);
    private final JButton analyzeBtn = new JButton("Analyze");
    private final JTextArea output = new JTextArea(22, 78);
    private final JLabel status = new JLabel("Ready.");

    private static volatile String LAST_URL = "";
    private static volatile String LAST_BODY_PREVIEW = "";

    public RiskForecastGUI() {
        super("Stock");
        setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        setLayout(new BorderLayout());

        JPanel left = new JPanel(new GridBagLayout());
        left.setBorder(new EmptyBorder(12, 12, 12, 12));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 6, 6, 6);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        gbc.gridx = 0; gbc.gridy = 0; left.add(new JLabel("Ticker:"), gbc);
        gbc.gridx = 1; gbc.gridy = 0; left.add(tickerField, gbc);
        gbc.gridx = 0; gbc.gridy = 1; gbc.gridwidth = 2; left.add(analyzeBtn, gbc);

        output.setEditable(false);
        output.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        JScrollPane scroll = new JScrollPane(output);
        scroll.setBorder(new EmptyBorder(12, 12, 12, 12));

        JPanel south = new JPanel(new BorderLayout());
        south.setBorder(new EmptyBorder(4, 8, 4, 8));
        south.add(status, BorderLayout.WEST);

        add(left, BorderLayout.WEST);
        add(scroll, BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);

        analyzeBtn.addActionListener(this::onAnalyze);
        pack();
        setLocationRelativeTo(null);
        setVisible(true);
    }

    private void onAnalyze(ActionEvent e) {
        String symbol = tickerField.getText().trim().toUpperCase(Locale.ROOT);
        if (symbol.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Enter a ticker (e.g., AAPL).", "Error", JOptionPane.ERROR_MESSAGE);
            return;
        }

        analyzeBtn.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        status.setText("Fetching " + symbol + "…");
        output.setText("");

        SwingWorker<Void, Void> worker = new SwingWorker<>() {
            String report = "";
            String err = null;

            @Override protected Void doInBackground() {
                try {
                    List<Bar> series = fetchStooq(symbol);
                    series.sort(Comparator.comparing(b -> b.date));

                    if (series.isEmpty()) {
                        report = "No rows parsed from Stooq.\n\n"
                                + "Last URL: " + LAST_URL + "\n"
                                + "Preview:\n" + LAST_BODY_PREVIEW + "\n";
                        return null;
                    }

                    Bar first = series.get(0);
                    Bar last  = series.get(series.size() - 1);

                    report = String.format(Locale.US,
                            "=== Stock Risk & Forecast ===%n" +
                                    "Source: Stooq for now (close, unadjusted)%n" +
                                    "Fetched %,d rows: %s \u2192 %s  (last close $%.2f)%n",
                            series.size(), first.date, last.date, last.close);

                    return null;
                } catch (Exception ex) {
                    err = ex.getMessage();
                    return null;
                }
            }

            @Override protected void done() {
                analyzeBtn.setEnabled(true);
                setCursor(Cursor.getDefaultCursor());
                if (err != null) {
                    status.setText("Error.");
                    JOptionPane.showMessageDialog(RiskForecastGUI.this, err, "Error", JOptionPane.ERROR_MESSAGE);
                } else {
                    status.setText("Done.");
                    output.setText(report);
                    output.setCaretPosition(0);
                }
            }
        };
        worker.execute();
    }

    static class Bar {
        final LocalDate date;
        final double close;
        Bar(LocalDate d, double c) { this.date = d; this.close = c; }
    }

    static List<Bar> fetchStooq(String symbol) throws Exception {
        String s = symbol.toLowerCase(Locale.ROOT);
        if (!s.contains(".")) s = s + ".us";
        String url = "https://stooq.com/q/d/l/?s=" + s + "&i=d";
        LAST_URL = url;

        HttpClient client = HttpClient.newHttpClient();
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", "RiskForecastGUI/Stage1")
                .GET()
                .build();
        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() != 200) throw new IOException("HTTP " + resp.statusCode() + " for " + url);

        String body = resp.body();
        LAST_BODY_PREVIEW = body.length() > 300 ? body.substring(0, 300) + "…" : body;

        List<Bar> out = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(new StringReader(body))) {
            String header = br.readLine();
            if (header == null || !header.toLowerCase(Locale.ROOT).startsWith("date")) {
                throw new IOException("Unexpected Stooq CSV header: " + header);
            }
            String line;
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd");
            while ((line = br.readLine()) != null) {
                if (line.isBlank() || line.contains("No data")) continue;
                String[] p = line.split(",");
                if (p.length < 5) continue;
                try {
                    LocalDate d = LocalDate.parse(p[0].trim(), fmt);
                    double close = Double.parseDouble(p[4].trim());
                    out.add(new Bar(d, close));
                } catch (Exception ignore) {}
            }
        }
        return out;
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(RiskForecastGUI::new);
    }
}
