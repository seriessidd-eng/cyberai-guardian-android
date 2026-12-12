package com.cyberai.guardian;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebChromeClient;
import android.webkit.PermissionRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * CYBERAI Guardian — native Android client for the OpenClaw CYBERAI stack.
 *
 * Not a chat shell: a mission surface with a live, visible avatar that speaks
 * the agent's answer, a specialist fleet roster, an approval gate, and an
 * evidence trail — all served by the local Guardian server, which is bridged
 * to the real OpenClaw Gateway.
 */
public class MainActivity extends Activity {

    static final String PREFS = "cyberai_guardian";
    static final String DEFAULT_URL = "http://192.168.100.44:4180";

    // Candidate Guardian origins, most specific first.
    // 127.0.0.1 is reached through `adb reverse tcp:4180 tcp:4180` and is a
    // secure context in Chromium, so WebRTC getUserMedia (camera/mic) works.
    // The LAN address stays as the fallback for direct Wi-Fi access, where the
    // Circle Room can still join but the browser blocks camera capture.
    static final String[] URL_CANDIDATES = {
            "http://127.0.0.1:4180",
            "http://192.168.100.44:4180",
    };

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newFixedThreadPool(4);

    private SharedPreferences prefs;
    private Api api;

    private LinearLayout content;
    private TextView statusBar;
    private TextView connBadge;
    private LinearLayout tabBar;
    private final List<Button> tabButtons = new ArrayList<>();

    private AvatarView avatarView;
    private TextView avatarState;
    private TextView avatarTranscript;
    private TextView missionStatus;
    private TextView missionResult;
    private LinearLayout missionList;
    private LinearLayout fleetList;
    private LinearLayout evidenceList;
    private LinearLayout approvalsList;
    private LinearLayout circleList;
    private TextView circleShareState;
    private WebView circleWeb;
    private Spinner agentSpinner;
    private EditText goalInput;
    private String[] agentIds = new String[0];

    // ------------------------------------------------------------ lifecycle
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        setContentView(buildUi());
        api = new Api(
                prefs.getString("url", DEFAULT_URL),
                prefs.getString("token", ""));
        if (prefs.getString("token", "").isEmpty()) {
            showConnectSheet();
        } else {
            resolveAndConnect();
        }
    }

    /** Probe the candidate Guardian origins and bind to the first that answers. */
    private void resolveAndConnect() {
        final String token = prefs.getString("token", "");
        final String preferred = prefs.getString("url", "");
        io.execute(() -> {
            // Probe in candidate order (localhost first — it is the secure
            // context WebRTC needs), then the user's stored preference, then
            // the LAN fallback. Never let a stored LAN URL win over a working
            // localhost origin.
            String winner = null;
            for (String candidate : URL_CANDIDATES) {
                if (ping(candidate)) { winner = candidate; break; }
            }
            if (winner == null && !preferred.isEmpty() && !preferred.equals(winner)
                    && ping(preferred)) {
                winner = preferred;
            }
            final String base = winner;
            ui.post(() -> {
                if (base == null) {
                    statusBar.setText("guardian unreachable — tap to retry");
                    return;
                }
                String previous = prefs.getString("url", "");
                prefs.edit().putString("url", base).apply();
                api = new Api(base, token);
                refreshAll();
                if (!base.equals(previous) && circleWeb != null) loadCircleRoom();
            });
        });
    }

    /** True when the Guardian host answers /api/ping at this origin. */
    private boolean ping(String base) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(base + "/api/ping").openConnection();
            c.setConnectTimeout(2500);
            c.setReadTimeout(2500);
            c.setRequestMethod("GET");
            int code = c.getResponseCode();
            c.disconnect();
            return code == 200;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
        if (avatarView != null) avatarView.release();
    }

    // ------------------------------------------------------------------ ui
    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0A0710"));

        // top bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(14), dp(10), dp(14), dp(10));
        top.setBackgroundColor(Color.parseColor("#120C1A"));

        TextView brand = text("CYBERAI GUARDIAN", 15, Color.parseColor("#E8CFA0"));
        brand.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(brand);

        statusBar = text("offline", 11, Color.parseColor("#C3B2C9"));
        statusBar.setPadding(dp(10), 0, 0, 0);
        top.addView(statusBar);

        connBadge = text("●", 14, Color.parseColor("#E2435A"));
        connBadge.setPadding(dp(8), 0, dp(0), 0);
        top.addView(connBadge);

        TextView settings = text("settings", 12, Color.parseColor("#C3B2C9"));
        settings.setPadding(dp(12), 0, 0, 0);
        settings.setOnClickListener(v -> showConnectSheet());
        top.addView(settings);
        root.addView(top);

        // content
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // tabs
        tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setBackgroundColor(Color.parseColor("#1A1124"));
        root.addView(tabBar);

        String[] tabs = {"Mission", "Avatar", "Fleet", "Circle", "Evidence", "Gates"};
        for (int i = 0; i < tabs.length; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setText(tabs[i]);
            b.setAllCaps(false);
            b.setTextSize(11);
            b.setTextColor(Color.parseColor("#C3B2C9"));
            b.setBackgroundColor(Color.parseColor("#1A1124"));
            b.setPadding(dp(4), dp(10), dp(4), dp(10));
            b.setOnClickListener(v -> selectTab(idx));
            tabBar.addView(b, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tabButtons.add(b);
        }
        selectTab(0);
        return root;
    }

    private void selectTab(int idx) {
        for (int i = 0; i < tabButtons.size(); i++) {
            Button tb = tabButtons.get(i);
            tb.setTextColor(i == idx ? Color.parseColor("#F5EEF6") : Color.parseColor("#8A7A92"));
            GradientDrawable g = new GradientDrawable();
            g.setColor(i == idx ? Color.parseColor("#6B0F2A") : Color.parseColor("#1A1124"));
            g.setCornerRadius(dp(10));
            tb.setBackground(g);
        }
        content.removeAllViews();
        switch (idx) {
            case 0: buildMissionTab(); break;
            case 1: buildAvatarTab(); break;
            case 2: buildFleetTab(); break;
            case 3: buildCircleTab(); break;
            case 4: buildEvidenceTab(); break;
            case 5: buildApprovalsTab(); break;
            default: break;
        }
    }

    // ---------------------------------------------------------- mission tab
    private void buildMissionTab() {
        ScrollView scroll = scroll();
        LinearLayout col = column();
        scroll.addView(col);

        col.addView(text("What do you want Guardian to accomplish?", 17,
                Color.parseColor("#F5EEF6")));
        col.addView(text("One sentence. Guardian routes it to a specialist agent, "
                + "runs it under the OpenClaw CYBERAI fleet, and keeps every step auditable.",
                12, Color.parseColor("#C3B2C9")));

        goalInput = new EditText(this);
        goalInput.setHint("e.g. Triage tonight's Wazuh alerts and draft a containment plan");
        goalInput.setTextColor(Color.parseColor("#F5EEF6"));
        goalInput.setHintTextColor(Color.parseColor("#8A7A92"));
        goalInput.setBackgroundColor(Color.parseColor("#1A1124"));
        goalInput.setPadding(dp(12), dp(12), dp(12), dp(12));
        col.addView(goalInput, lp(-1, -2, 0, 0));

        agentSpinner = new Spinner(this);
        GradientDrawable spinBg = new GradientDrawable();
        spinBg.setColor(Color.parseColor("#1A1124"));
        spinBg.setCornerRadius(dp(10));
        spinBg.setStroke(dp(1), Color.parseColor("#2C1D3A"));
        agentSpinner.setBackground(spinBg);
        col.addView(agentSpinner, lp(-1, -2, 0, 0));

        Button run = button("Run mission", "#6B0F2A", "#F5EEF6");
        run.setOnClickListener(v -> runMission());
        col.addView(run, lp(-1, -2, 0, 0));

        missionStatus = text("idle", 12, Color.parseColor("#C3B2C9"));
        col.addView(missionStatus);
        missionResult = text("", 13, Color.parseColor("#F5EEF6"));
        col.addView(missionResult);

        col.addView(text("RECENT MISSIONS", 11, Color.parseColor("#8A7A92")));
        missionList = column();
        col.addView(missionList);
        content.addView(scroll, lp(-1, -1, 0, 0));
        refreshMissions();
    }

    private void runMission() {
        String goal = goalInput.getText().toString().trim();
        if (goal.isEmpty()) {
            missionStatus.setText("Type a goal first.");
            return;
        }
        String agent = agentIds.length > 0
                ? String.valueOf(agentSpinner.getSelectedItem())
                : "main";
        missionStatus.setText("admitting mission to " + agent + "…");
        missionResult.setText("");
        io.execute(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("message", goal);
                body.put("agentId", agent);
                JSONObject ack = api.post("/api/mission", body);
                String runId = ack.optString("runId", "?");
                ui.post(() -> {
                    missionStatus.setText("run " + runId + " · starting");
                    avatarView.setSpeaking(false);
                });
                JSONObject mission = waitForMission(runId, 180000);
                String result = mission.optString("result", "");
                ui.post(() -> {
                    missionStatus.setText("run " + runId + " · "
                            + mission.optString("status", "done"));
                    missionResult.setText(result);
                    refreshMissions();
                });
                if (!result.isEmpty()) speakNow(result);
            } catch (Exception e) {
                ui.post(() -> missionStatus.setText("failed: " + e.getMessage()));
            }
        });
    }

    private JSONObject waitForMission(String runId, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        JSONObject last = new JSONObject();
        while (System.currentTimeMillis() < deadline) {
            JSONObject state = api.get("/api/state");
            JSONArray arr = state.optJSONArray("missions");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject m = arr.optJSONObject(i);
                    if (m != null && runId.equals(m.optString("runId", ""))) {
                        last = m;
                        String status = m.optString("status", "");
                        if ("done".equals(status) || "failed".equals(status)) return m;
                    }
                }
            }
            Thread.sleep(2000);
        }
        return last;
    }

    private void refreshMissions() {
        io.execute(() -> {
            try {
                JSONObject state = api.get("/api/state");
                JSONArray arr = state.optJSONArray("missions");
                List<String> lines = new ArrayList<>();
                if (arr != null) {
                    for (int i = 0; i < Math.min(arr.length(), 12); i++) {
                        JSONObject m = arr.optJSONObject(i);
                        if (m == null) continue;
                        lines.add(m.optString("agentId", "?") + " · "
                                + m.optString("status", "?") + "\n"
                                + m.optString("goal", "") + "\n"
                                + m.optString("result", "").trim());
                    }
                }
                ui.post(() -> {
                    missionList.removeAllViews();
                    if (lines.isEmpty()) {
                        missionList.addView(text("No missions yet.", 12,
                                Color.parseColor("#8A7A92")));
                        return;
                    }
                    for (String line : lines) {
                        TextView t = text(line, 12, Color.parseColor("#F5EEF6"));
                        t.setBackground(card());
                        t.setPadding(dp(10), dp(8), dp(10), dp(8));
                        missionList.addView(t, lp(-1, -2, 0, 4));
                    }
                });
            } catch (Exception ignored) {
                // surface through status bar only
            }
        });
    }

    // ----------------------------------------------------------- avatar tab
    private void buildAvatarTab() {
        LinearLayout col = column();
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        avatarView = new AvatarView(this);
        col.addView(avatarView, new LinearLayout.LayoutParams(dp(280), dp(280)));
        watchAvatarState();

        TextView state = text("LIVE AVATAR · idle", 12, Color.parseColor("#E8CFA0"));
        avatarState = state;
        col.addView(state);

        Button speak = button("Speak latest reply", "#22162E", "#E8CFA0");
        speak.setOnClickListener(v -> speakLast());
        col.addView(speak, lp(dp(220), dp(48), 0, 0));

        Button ask = button("Ask & Speak", "#6B0F2A", "#F5EEF6");
        ask.setOnClickListener(v -> {
            final EditText input = new EditText(this);
            input.setHint("What should the avatar say?");
            input.setTextColor(Color.parseColor("#F5EEF6"));
            input.setHintTextColor(Color.parseColor("#8A7A92"));
            input.setBackgroundColor(Color.parseColor("#1A1124"));
            input.setPadding(dp(12), dp(12), dp(12), dp(12));
            final android.app.AlertDialog dialog = new AlertDialog.Builder(this)
                    .setTitle("Ask Guardian")
                    .setView(input)
                    .setPositiveButton("Ask", null)
                    .setNegativeButton("Cancel", null)
                    .create();
            dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                    .setOnClickListener(v2 -> {
                        String q = input.getText().toString().trim();
                        dialog.dismiss();
                        if (!q.isEmpty()) askAndSpeak(q);
                    }));
            dialog.show();
        });
        col.addView(ask, lp(dp(220), dp(48), 0, 0));

        avatarTranscript = text("", 13, Color.parseColor("#F5EEF6"));
        avatarTranscript.setPadding(dp(16), dp(12), dp(16), dp(12));
        col.addView(avatarTranscript);

        ScrollView scroll = scroll();
        scroll.addView(col);
        content.addView(scroll, lp(-1, -1, 0, 0));
    }

    private void setAvatarState(String label) {
        if (avatarState == null) return;
        avatarState.setText(label);
    }

    /** Poll the avatar's own state so the caption follows the animation. */
    private void watchAvatarState() {
        ui.postDelayed(() -> {
            if (avatarView == null) return;
            int s = avatarView.getState();
            if (s == AvatarView.STATE_SPEAKING) {
                setAvatarState("LIVE AVATAR · speaking");
            } else if (s == AvatarView.STATE_THINKING) {
                setAvatarState("LIVE AVATAR · thinking");
            } else if (s == AvatarView.STATE_LISTENING) {
                setAvatarState("LIVE AVATAR · listening");
            } else if (s == AvatarView.STATE_APPROVAL) {
                setAvatarState("LIVE AVATAR · awaiting approval");
            } else {
                setAvatarState("LIVE AVATAR · idle");
            }
            watchAvatarState();
        }, 120);
    }

    private void speakLast() {
        io.execute(() -> {
            try {
                JSONObject r = api.get("/api/avatar/last");
                String text = r.optString("text", "");
                if (text.isEmpty()) {
                    ui.post(() -> toast("No completed mission yet"));
                    return;
                }
                speakNow(text);
            } catch (Exception e) {
                ui.post(() -> toast("failed: " + e.getMessage()));
            }
        });
    }

    private void askAndSpeak(String question) {
        io.execute(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("message", question);
                body.put("agentId", "fast");
                JSONObject ack = api.post("/api/mission", body);
                JSONObject mission = waitForMission(ack.optString("runId", ""), 180000);
                String result = mission.optString("result", "").trim();
                if (result.isEmpty()) result = question;
                speakNow(result);
            } catch (Exception e) {
                ui.post(() -> toast("failed: " + e.getMessage()));
            }
        });
    }

    /** Fetch WAV from the Guardian server and play it with lip-sync on the avatar. */
    private void speakNow(String text) {
        ui.post(() -> {
            if (avatarTranscript != null) avatarTranscript.setText(text);
            if (avatarView != null) avatarView.setSpeaking(true);
            setAvatarState("LIVE AVATAR · speaking");
        });
        io.execute(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("text", text);
                JSONObject r = api.post("/api/avatar/speak", body);
                byte[] wav = android.util.Base64.decode(r.optString("audio", ""),
                        android.util.Base64.DEFAULT);
                int rate = r.optInt("sampleRate", 22050);
                ui.post(() -> {
                    if (avatarView != null) avatarView.speak(wav, rate);
                });
            } catch (Exception e) {
                ui.post(() -> {
                    if (avatarView != null) avatarView.setSpeaking(false);
                    toast("tts failed: " + e.getMessage());
                });
            }
        });
    }

    // ------------------------------------------------------------ fleet tab
    private void buildFleetTab() {
        ScrollView scroll = scroll();
        LinearLayout col = column();
        scroll.addView(col);
        col.addView(text("Specialist fleet", 17, Color.parseColor("#F5EEF6")));
        col.addView(text("Each agent runs in its own OpenClaw workspace with its own tool policy.",
                12, Color.parseColor("#C3B2C9")));
        fleetList = column();
        col.addView(fleetList);
        content.addView(scroll, lp(-1, -1, 0, 0));
        refreshFleet();
    }

    private void refreshFleet() {
        io.execute(() -> {
            try {
                JSONObject state = api.get("/api/state");
                JSONArray arr = state.optJSONArray("agents");
                List<JSONObject> agents = new ArrayList<>();
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject a = arr.optJSONObject(i);
                        if (a != null) agents.add(a);
                    }
                }
                ui.post(() -> {
                    if (agentSpinner != null) {
                        String[] ids = new String[agents.size()];
                        for (int i = 0; i < agents.size(); i++) ids[i] = agents.get(i).optString("id");
                        agentIds = ids;
                        ArrayAdapter<String> ad = new ArrayAdapter<>(this,
                                android.R.layout.simple_spinner_dropdown_item, ids);
                        agentSpinner.setAdapter(ad);
                    }
                    if (fleetList == null) return;
                    fleetList.removeAllViews();
                    for (JSONObject a : agents) {
                        LinearLayout row = column();
                        row.setBackground(card());
                        row.setPadding(dp(12), dp(10), dp(12), dp(10));
                        TextView name = text(a.optString("id", "?"), 14,
                                Color.parseColor("#E8CFA0"));
                        name.setTypeface(Typeface.DEFAULT_BOLD);
                        row.addView(name);
                        String displayName = a.optString("name", "");
                        if (!displayName.isEmpty() && !displayName.equals(a.optString("id", ""))) {
                            row.addView(text(displayName, 12, Color.parseColor("#C3B2C9")));
                        }
                        row.addView(text("model  " + a.optString("model", "n/a"), 11,
                                Color.parseColor("#8A7A92")));
                        JSONArray fb = a.optJSONArray("fallbacks");
                        if (fb != null && fb.length() > 0) {
                            StringBuilder sb = new StringBuilder("fallbacks  ");
                            for (int k = 0; k < fb.length(); k++) {
                                if (k > 0) sb.append(" · ");
                                sb.append(fb.optString(k, ""));
                            }
                            row.addView(text(sb.toString(), 10, Color.parseColor("#8A7A92")));
                        }
                        row.addView(text(a.optString("workspace", ""), 10,
                                Color.parseColor("#8A7A92")));
                        Button dispatch = button("Dispatch", "#22162E", "#E8CFA0");
                        final String id = a.optString("id", "");
                        dispatch.setOnClickListener(v -> {
                            selectTab(0);
                            goalInput.setText("As " + id
                                    + ", analyze the current OpenClaw CYBERAI posture and "
                                    + "report the top three risks.");
                        });
                        row.addView(dispatch, lp(-1, dp(42), 0, 0));
                        fleetList.addView(row, lp(-1, -2, 0, 6));
                    }
                });
            } catch (Exception e) {
                ui.post(() -> toast("fleet failed: " + e.getMessage()));
            }
        });
    }

    // ----------------------------------------------------------- circle tab
    private void buildCircleTab() {
        LinearLayout col = column();
        // The Circle tab is the only tab that was not wrapped in a ScrollView,
        // so the room surface (380dp) pushed the room-state roster off-screen
        // with no way to reach it.
        ScrollView scroll = scroll();
        scroll.addView(col, lp(-1, -2, 0, 0));
        content.addView(scroll, lp(-1, -1, 0, 0));

        col.addView(text("Circle room", 17, Color.parseColor("#F5EEF6")));
        col.addView(text("Live multi-party WebRTC room served by the Guardian host — camera, mic and screen share.",
                12, Color.parseColor("#C3B2C9")));

        // Live room surface: the Guardian host serves the real LiveKit client
        // page. The token is injected into the page's localStorage (never into
        // the APK bundle) and the page reloads to auto-join.
        circleWeb = new WebView(this);
        WebSettings ws = circleWeb.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setUseWideViewPort(false);
        ws.setLoadWithOverviewMode(false);
        ws.setBuiltInZoomControls(false);
        ws.setDisplayZoomControls(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ws.setSafeBrowsingEnabled(false);
        }
        circleWeb.setWebViewClient(new WebViewClient() {
            private boolean injected = false;

            @Override
            public void onPageFinished(WebView view, String url) {
                if (injected) return;
                injected = true;
                String token = prefs.getString("token", "");
                if (token.isEmpty()) return;
                String identity = "android-" + android.os.Build.MODEL.replaceAll("[^A-Za-z0-9]", "").toLowerCase();
                String js = "try{localStorage.setItem('guardianToken',"
                        + JSONObject.quote(token) + ");localStorage.setItem('circleIdentity',"
                        + JSONObject.quote(identity) + ");location.reload();}catch(e){}";
                view.evaluateJavascript(js, null);
            }
        });
        circleWeb.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest request) {
                // The Circle Room page asks for camera + mic. Grant only those
                // resources, and only once the OS permission is actually held.
                boolean cameraOk = checkSelfPermission(Manifest.permission.CAMERA)
                        == PackageManager.PERMISSION_GRANTED;
                boolean micOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED;
                if (cameraOk && micOk) {
                    request.grant(request.getResources());
                } else {
                    request.deny();
                    runOnUiThread(() -> toast("camera + mic permission needed for the Circle Room"));
                }
            }
        });
        circleWeb.setBackgroundColor(Color.parseColor("#0A0710"));
        // Fixed height: the room surface is the point of this tab, and a
        // weighted child collapses to zero once the agent list below grows.
        // 380dp shows the room header plus a two-up tile row without scrolling.
        col.addView(circleWeb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(380)));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        Button share = button("Start screen share", "#22162E", "#E8CFA0");
        share.setOnClickListener(v -> startScreenShare());
        actions.addView(share, lp(-1, dp(46), 0, 0));
        col.addView(actions, lp(-1, dp(50), 0, 0));

        TextView shareState = text("screen share: off", 11, Color.parseColor("#C3B2C9"));
        this.circleShareState = shareState;
        // The ROOM STATE label must come before the list it titles, and the
        // list is cleared on every refresh so entries never accumulate.
        col.addView(text("ROOM STATE", 11, Color.parseColor("#8A7A92")));
        col.addView(shareState);
        circleList = new LinearLayout(this);
        circleList.setOrientation(LinearLayout.VERTICAL);
        col.addView(circleList);

        loadCircleRoom();
        refreshCircle();
        // Poll the live roster so people joining/leaving appear without a
        // manual refresh. The roster endpoint is cheap and read-only.
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) return;
                refreshCircle();
                ui.postDelayed(this, 5000);
            }
        }, 5000);
    }

    private void loadCircleRoom() {
        if (circleWeb == null) return;
        String url = prefs.getString("url", DEFAULT_URL).trim();
        if (url.isEmpty()) return;
        if (!url.endsWith("/")) url = url + "/";
        circleWeb.loadUrl(url + "circle.html?autojoin=1");
    }

    private void startScreenShare() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 41);
        }
        try {
            Intent i = new Intent(this, ScreenShareService.class);
            i.setAction(ScreenShareService.ACTION_START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i);
            else startService(i);
            toast("grant the capture prompt, then the dashboard shows your screen");
        } catch (Exception e) {
            toast("screen share failed: " + e.getMessage());
        }
    }

    private void refreshCircle() {
        io.execute(() -> {
            try {
                // The real roster comes from LiveKit via the Guardian server —
                // not from OpenClaw sessions, which are a different thing.
                JSONObject room = api.get("/api/circle/participants");
                JSONArray people = room.optJSONArray("participants");
                List<String> lines = new ArrayList<>();
                if (people != null) {
                    for (int i = 0; i < people.length(); i++) {
                        JSONObject p = people.optJSONObject(i);
                        if (p == null) continue;
                        JSONArray tracks = p.optJSONArray("tracks");
                        List<String> kinds = new ArrayList<>();
                        if (tracks != null) {
                            for (int t = 0; t < tracks.length(); t++) {
                                String k = tracks.optString(t, "");
                                if (!k.isEmpty() && !kinds.contains(k)) kinds.add(k);
                            }
                        }
                        String who = p.optString("identity", "?");
                        String state = p.optString("state", "");
                        String media = kinds.isEmpty() ? "no media" : String.join("+", kinds);
                        lines.add("• " + who + " · " + (state.isEmpty() ? "joined" : state.toLowerCase())
                                + " · " + media);
                    }
                }
                if (lines.isEmpty()) lines.add("• room is empty");
                final List<String> finalLines = lines;
                ui.post(() -> {
                    if (circleList == null) return;
                    circleList.removeAllViews();
                    for (String line : finalLines) {
                        circleList.addView(text(line, 12, Color.parseColor("#F5EEF6")));
                    }
                });
            } catch (Exception ignored) {
                // non-fatal: the room surface itself still shows participants
            }
        });
    }

    // --------------------------------------------------------- evidence tab
    private void buildEvidenceTab() {
        ScrollView scroll = scroll();
        LinearLayout col = column();
        scroll.addView(col);
        col.addView(text("Evidence trail", 17, Color.parseColor("#F5EEF6")));
        col.addView(text("Live from the Gateway audit log. Metadata only — no secrets.",
                12, Color.parseColor("#C3B2C9")));
        evidenceList = column();
        col.addView(evidenceList);
        content.addView(scroll, lp(-1, -1, 0, 0));
        refreshEvidence();
    }

    private void refreshEvidence() {
        io.execute(() -> {
            try {
                JSONObject state = api.get("/api/state");
                JSONArray arr = state.optJSONArray("audit");
                List<String> lines = new ArrayList<>();
                if (arr != null) {
                    for (int i = 0; i < Math.min(arr.length(), 30); i++) {
                        JSONObject e = arr.optJSONObject(i);
                        if (e == null) continue;
                        lines.add("#" + e.optLong("sequence", 0) + "  "
                                + e.optString("kind", "") + "\n"
                                + e.optString("action", "") + " · "
                                + e.optString("status", "") + "\n"
                                + e.optString("agentId", "") + " · "
                                + e.optString("toolName", ""));
                    }
                }
                ui.post(() -> {
                    if (evidenceList == null) return;
                    evidenceList.removeAllViews();
                    for (String line : lines) {
                        TextView t = text(line, 11, Color.parseColor("#F5EEF6"));
                        t.setBackground(card());
                        t.setPadding(dp(10), dp(8), dp(10), dp(8));
                        evidenceList.addView(t, lp(-1, -2, 0, 4));
                    }
                });
            } catch (Exception ignored) {
                // non-fatal
            }
        });
    }

    // --------------------------------------------------------- approvals tab
    private void buildApprovalsTab() {
        ScrollView scroll = scroll();
        LinearLayout col = column();
        scroll.addView(col);
        col.addView(text("Approval gates", 17, Color.parseColor("#F5EEF6")));
        col.addView(text("Containment, credential changes, external writes and irreversible ops "
                + "require your explicit approval.", 12, Color.parseColor("#C3B2C9")));
        approvalsList = column();
        col.addView(approvalsList);
        content.addView(scroll, lp(-1, -1, 0, 0));
        refreshApprovals();
    }

    private void refreshApprovals() {
        io.execute(() -> {
            try {
                JSONObject state = api.get("/api/state");
                JSONArray arr = state.optJSONArray("approvals");
                List<JSONObject> pending = new ArrayList<>();
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject a = arr.optJSONObject(i);
                        if (a != null) pending.add(a);
                    }
                }
                ui.post(() -> {
                    if (approvalsList == null) return;
                    approvalsList.removeAllViews();
                    if (pending.isEmpty()) {
                        approvalsList.addView(text("No pending approvals. Guardian is in "
                                + "observe/advise mode.", 12, Color.parseColor("#8A7A92")));
                        return;
                    }
                    for (JSONObject a : pending) {
                        LinearLayout row = column();
                        row.setBackground(card());
                        row.setPadding(dp(12), dp(10), dp(12), dp(10));
                        row.addView(text(a.optString("title", "Pending approval"), 13,
                                Color.parseColor("#F5EEF6")));
                        row.addView(text(a.optString("id", ""), 10,
                                Color.parseColor("#8A7A92")));
                        LinearLayout actions = new LinearLayout(this);
                        actions.setOrientation(LinearLayout.HORIZONTAL);
                        Button approve = button("Approve", "#1F5138", "#35C08A");
                        Button deny = button("Deny", "#7F1D1D", "#FCA5A5");
                        final String id = a.optString("id", "");
                        approve.setOnClickListener(v -> resolveApproval(id, "approve"));
                        deny.setOnClickListener(v -> resolveApproval(id, "deny"));
                        actions.addView(approve, lp(0, dp(44), 1f, 0));
                        actions.addView(deny, lp(0, dp(44), 1f, 0));
                        row.addView(actions);
                        approvalsList.addView(row, lp(-1, -2, 0, 6));
                    }
                });
            } catch (Exception ignored) {
                // non-fatal
            }
        });
    }

    private void resolveApproval(String id, String decision) {
        io.execute(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("id", id);
                body.put("decision", decision);
                api.post("/api/approvals", body);
                ui.post(() -> {
                    toast(decision + " sent");
                    refreshApprovals();
                });
            } catch (Exception e) {
                ui.post(() -> toast("approval failed: " + e.getMessage()));
            }
        });
    }

    // ------------------------------------------------------------- connect
    private void showConnectSheet() {
        LinearLayout col = column();
        col.setPadding(dp(20), dp(20), dp(20), dp(20));
        col.addView(text("Connect to Guardian", 18, Color.parseColor("#E8CFA0")));
        col.addView(text("The Guardian server runs on your Kali host and bridges to the "
                + "OpenClaw Gateway. Reach it over the LAN.", 12, Color.parseColor("#C3B2C9")));

        final EditText url = new EditText(this);
        url.setHint(DEFAULT_URL);
        url.setText(prefs.getString("url", DEFAULT_URL));
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        url.setTextColor(Color.parseColor("#F5EEF6"));
        url.setBackgroundColor(Color.parseColor("#1A1124"));
        url.setPadding(dp(12), dp(12), dp(12), dp(12));
        col.addView(url, lp(-1, -2, 0, 0));

        final EditText token = new EditText(this);
        token.setHint("access token (see .run/access-token.txt on the host)");
        token.setText(prefs.getString("token", ""));
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setTextColor(Color.parseColor("#F5EEF6"));
        token.setBackgroundColor(Color.parseColor("#1A1124"));
        token.setPadding(dp(12), dp(12), dp(12), dp(12));
        col.addView(token, lp(-1, -2, 0, 0));

        Button connect = button("Connect", "#6B0F2A", "#F5EEF6");
        connect.setOnClickListener(v -> {
            final String entered = url.getText().toString().trim();
            prefs.edit().putString("url", entered)
                    .putString("token", token.getText().toString().trim()).apply();
            api = new Api(entered, token.getText().toString().trim());
            dismissSheet();
            resolveAndConnect();
        });
        col.addView(connect, lp(-1, dp(50), 0, 0));

        sheet = new AlertDialog.Builder(this)
                .setView(col)
                .setCancelable(false)
                .create();
        sheet.show();
    }

    private AlertDialog sheet;

    private void dismissSheet() {
        if (sheet != null) {
            sheet.dismiss();
            sheet = null;
        }
    }

    private void refreshAll() {
        refreshFleet();
        refreshMissions();
        refreshEvidence();
        refreshApprovals();
        io.execute(() -> {
            try {
                JSONObject state = api.get("/api/state");
                JSONObject gw = state.optJSONObject("gateway");
                ui.post(() -> {
                    connBadge.setTextColor(Color.parseColor("#35C08A"));
                    if (gw != null) {
                        String ver = gw.optString("version", "");
                        String proto = gw.optString("protocol", "");
                        String st = gw.optString("state", "");
                        statusBar.setText("gateway " + st
                                + (ver.isEmpty() ? "" : " · v" + ver)
                                + (proto.isEmpty() ? "" : " · proto " + proto));
                    } else {
                        statusBar.setText("gateway connected");
                    }
                });
            } catch (Exception e) {
                ui.post(() -> {
                    connBadge.setTextColor(Color.parseColor("#E2435A"));
                    statusBar.setText("offline: " + e.getMessage());
                });
            }
        });
    }

    // -------------------------------------------------------------- helpers
    private TextView text(String s, float size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private Button button(String label, String bg, String fg) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor(fg));
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor(bg));
        g.setCornerRadius(dp(10));
        g.setStroke(dp(1), Color.parseColor("#2C1D3A"));
        b.setBackground(g);
        b.setTextSize(13);
        b.setPadding(dp(12), dp(10), dp(12), dp(10));
        return b;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(16), dp(16), dp(16), dp(16));
        return l;
    }

    private ScrollView scroll() {
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        return s;
    }

    private GradientDrawable card() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor("#1A1124"));
        g.setCornerRadius(dp(12));
        g.setStroke(dp(1), Color.parseColor("#2C1D3A"));
        return g;
    }

    private LinearLayout.LayoutParams lp(int w, int h, float weight, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                w == -1 ? ViewGroup.LayoutParams.MATCH_PARENT : w,
                h == -2 ? ViewGroup.LayoutParams.WRAP_CONTENT : h);
        p.weight = weight;
        p.bottomMargin = dp(bottom);
        return p;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    /** Minimal JSON HTTP client for the Guardian server. */
    static class Api {
        private final String base;
        private final String token;

        Api(String base, String token) {
            this.base = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
            this.token = token;
        }

        JSONObject get(String path) throws Exception {
            HttpURLConnection c = open(path, "GET");
            byte[] body = readAll(c.getInputStream());
            c.disconnect();
            return parse(body);
        }

        JSONObject post(String path, JSONObject payload) throws Exception {
            HttpURLConnection c = open(path, "POST");
            c.setDoOutput(true);
            c.setRequestProperty("content-type", "application/json");
            byte[] data = payload.toString().getBytes(StandardCharsets.UTF_8);
            c.getOutputStream().write(data);
            int code = c.getResponseCode();
            byte[] body = code >= 400 ? readAll(c.getErrorStream()) : readAll(c.getInputStream());
            c.disconnect();
            JSONObject out = parse(body);
            if (code >= 400) {
                throw new IllegalStateException(out.optString("error", "http " + code));
            }
            return out;
        }

        private HttpURLConnection open(String path, String method) throws Exception {
            HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(8000);
            c.setReadTimeout(120000);
            c.setRequestProperty("X-Guardian-Token", token);
            return c;
        }

        private static byte[] readAll(InputStream in) throws Exception {
            if (in == null) return new byte[0];
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }

        private static JSONObject parse(byte[] body) throws Exception {
            String s = new String(body, StandardCharsets.UTF_8);
            if (s.isEmpty()) return new JSONObject();
            return new JSONObject(s);
        }
    }
}
