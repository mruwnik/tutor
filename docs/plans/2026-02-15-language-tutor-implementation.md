# Language Tutor Implementation Plan

> **For Claude:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Build a voice-first language learning web app that uses OpenAI's Realtime API via WebRTC, with a blackboard, vocabulary tracking with spaced repetition, and MCP tool support.

**Architecture:** Client-only ClojureScript + re-frame SPA. WebRTC connects directly to OpenAI Realtime API using ephemeral tokens. All data persisted in browser (localStorage for settings/profiles, IndexedDB for vocabulary).

**Tech Stack:** ClojureScript, re-frame, shadow-cljs, reagent, WebRTC browser APIs, IndexedDB (via idb npm package), markdown-it (for blackboard rendering)

---

## Project Structure

```
tutor/
  package.json
  shadow-cljs.edn
  resources/public/
    index.html
    css/style.css
  src/main/tutor/
    core.cljs                ; entry point, mount root
    db.cljs                  ; app-db schema, defaults
    events.cljs              ; re-frame event handlers
    subs.cljs                ; re-frame subscriptions
    views/
      app.cljs               ; root component, routing by app state
      setup.cljs             ; first-time setup wizard
      conversation.cljs      ; voice state indicator + transcript
      blackboard.cljs        ; blackboard panel (markdown rendered)
      settings.cljs          ; settings modal
      vocab.cljs             ; vocabulary panel
      profile_selector.cljs  ; profile dropdown
    fx/
      rtc.cljs               ; WebRTC connection effect handlers
      storage.cljs           ; localStorage read/write effects
      idb.cljs               ; IndexedDB effect handlers
    util/
      srs.cljs               ; SM-2 algorithm (pure functions)
      prompt.cljs            ; system prompt assembly (pure function)
      tools.cljs             ; tool definitions and response handling
  src/test/tutor/
    util/
      srs_test.cljs
      prompt_test.cljs
    tools_test.cljs
    events_test.cljs
```

---

### Task 1: Project Scaffolding

**Files:**
- Create: `package.json`
- Create: `shadow-cljs.edn`
- Create: `resources/public/index.html`
- Create: `resources/public/css/style.css`
- Create: `src/main/tutor/core.cljs`

**Step 1: Create package.json**

```json
{
  "name": "tutor",
  "version": "0.1.0",
  "private": true,
  "devDependencies": {
    "shadow-cljs": "^2.28.0",
    "karma": "^6.4.0",
    "karma-chrome-launcher": "^3.2.0",
    "karma-cljs-test": "^0.1.0"
  },
  "dependencies": {
    "react": "^18.3.0",
    "react-dom": "^18.3.0",
    "idb": "^8.0.0",
    "markdown-it": "^14.0.0"
  }
}
```

**Step 2: Create shadow-cljs.edn**

```clojure
{:source-paths ["src/main" "src/test"]

 :dependencies [[reagent "1.2.0"]
                [re-frame "1.4.3"]
                [day8.re-frame/tracing "0.6.2"]
                [cljs-ajax "0.8.4"]]

 :builds
 {:app {:target :browser
        :output-dir "resources/public/js/compiled"
        :asset-path "/js/compiled"
        :modules {:main {:init-fn tutor.core/init}}
        :devtools {:after-load tutor.core/mount-root}}

  :test {:target :karma
         :output-to "target/test/test.js"
         :ns-regexp "tutor\\..*-test$"}}}
```

**Step 3: Create index.html**

```html
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1.0">
  <title>Language Tutor</title>
  <link rel="stylesheet" href="/css/style.css">
</head>
<body>
  <div id="app"></div>
  <script src="/js/compiled/main.js"></script>
</body>
</html>
```

**Step 4: Create minimal style.css**

```css
*, *::before, *::after {
  box-sizing: border-box;
  margin: 0;
  padding: 0;
}

:root {
  --bg: #1a1a2e;
  --bg-surface: #16213e;
  --bg-elevated: #0f3460;
  --text: #e0e0e0;
  --text-muted: #8888aa;
  --accent: #e94560;
  --accent-soft: #533483;
  --success: #4ecca3;
  --border: #2a2a4a;
  --radius: 8px;
}

html, body, #app {
  height: 100%;
  width: 100%;
}

body {
  font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', system-ui, sans-serif;
  background: var(--bg);
  color: var(--text);
}

button {
  cursor: pointer;
  border: none;
  border-radius: var(--radius);
  padding: 0.5rem 1rem;
  font-size: 1rem;
  transition: opacity 0.2s;
}

button:hover { opacity: 0.85; }

button.primary {
  background: var(--accent);
  color: white;
  padding: 0.75rem 2rem;
  font-size: 1.1rem;
}

button.secondary {
  background: var(--bg-elevated);
  color: var(--text);
  border: 1px solid var(--border);
}

input, textarea, select {
  background: var(--bg-surface);
  color: var(--text);
  border: 1px solid var(--border);
  border-radius: var(--radius);
  padding: 0.5rem 0.75rem;
  font-size: 1rem;
  width: 100%;
}

input:focus, textarea:focus, select:focus {
  outline: none;
  border-color: var(--accent);
}

textarea { resize: vertical; min-height: 80px; }

.label {
  display: block;
  font-size: 0.85rem;
  color: var(--text-muted);
  margin-bottom: 0.25rem;
}
```

**Step 5: Create core.cljs entry point**

```clojure
(ns tutor.core
  (:require [reagent.dom :as rdom]
            [re-frame.core :as rf]
            [tutor.events]
            [tutor.subs]
            [tutor.views.app :as app]))

(defn mount-root []
  (rf/clear-subscription-cache!)
  (rdom/render [app/root]
               (.getElementById js/document "app")))

(defn init []
  (rf/dispatch-sync [:initialize])
  (mount-root))
```

**Step 6: Install deps and verify build**

Run: `npm install`
Expected: node_modules created, no errors

Run: `npx shadow-cljs compile app`
Expected: Compilation succeeds (will warn about missing namespaces — that's fine for now)

**Step 7: Commit**

```bash
git add package.json shadow-cljs.edn resources/ src/main/tutor/core.cljs
git commit -m "feat: project scaffolding with shadow-cljs + re-frame"
```

---

### Task 2: App-DB Schema, Events, and Subscriptions

**Files:**
- Create: `src/main/tutor/db.cljs`
- Create: `src/main/tutor/events.cljs`
- Create: `src/main/tutor/subs.cljs`
- Create: `src/main/tutor/views/app.cljs`

**Step 1: Create db.cljs with schema and defaults**

```clojure
(ns tutor.db)

(def default-profile
  {:id nil
   :name ""
   :api-key nil
   :voice "marin"
   :language ""
   :system-prompt ""
   :mcp-servers []
   :user-level nil
   :created-at nil})

(def default-db
  {:global {:api-key nil
            :active-profile-id nil}
   :profiles {}
   :session {:status :disconnected
             :pc nil
             :dc nil
             :error nil}
   :conversation {:items []
                  :is-speaking false
                  :is-responding false}
   :board {:sections []}
   :vocab {:current-session []
           :by-profile {}}
   :ui {:show-settings false
        :show-vocab false
        :setup-step nil}})
```

**Step 2: Create events.cljs with initialize and basic events**

```clojure
(ns tutor.events
  (:require [re-frame.core :as rf]
            [tutor.db :as db]))

(rf/reg-event-db
 :initialize
 (fn [_ _]
   db/default-db))

(rf/reg-event-db
 :set-ui
 (fn [db [_ key value]]
   (assoc-in db [:ui key] value)))
```

**Step 3: Create subs.cljs with basic subscriptions**

```clojure
(ns tutor.subs
  (:require [re-frame.core :as rf]))

;; -- Global --
(rf/reg-sub :global (fn [db _] (:global db)))
(rf/reg-sub :api-key (fn [db _] (get-in db [:global :api-key])))
(rf/reg-sub :active-profile-id (fn [db _] (get-in db [:global :active-profile-id])))

;; -- Profiles --
(rf/reg-sub :profiles (fn [db _] (:profiles db)))

(rf/reg-sub
 :active-profile
 :<- [:active-profile-id]
 :<- [:profiles]
 (fn [[id profiles] _]
   (get profiles id)))

(rf/reg-sub
 :effective-api-key
 :<- [:active-profile]
 :<- [:api-key]
 (fn [[profile global-key] _]
   (or (:api-key profile) global-key)))

;; -- Session --
(rf/reg-sub :session (fn [db _] (:session db)))
(rf/reg-sub :session-status (fn [db _] (get-in db [:session :status])))

;; -- Conversation --
(rf/reg-sub :conversation (fn [db _] (:conversation db)))
(rf/reg-sub :is-speaking (fn [db _] (get-in db [:conversation :is-speaking])))
(rf/reg-sub :is-responding (fn [db _] (get-in db [:conversation :is-responding])))
(rf/reg-sub :conversation-items (fn [db _] (get-in db [:conversation :items])))

;; -- Board --
(rf/reg-sub :board-sections (fn [db _] (get-in db [:board :sections])))

;; -- Vocab --
(rf/reg-sub :vocab-current-session (fn [db _] (get-in db [:vocab :current-session])))

(rf/reg-sub
 :vocab-for-profile
 :<- [:active-profile-id]
 (fn [profile-id [_ db]]
   (get-in db [:vocab :by-profile profile-id] [])))

;; -- UI --
(rf/reg-sub :ui (fn [db _] (:ui db)))
(rf/reg-sub :show-settings (fn [db _] (get-in db [:ui :show-settings])))
(rf/reg-sub :show-vocab (fn [db _] (get-in db [:ui :show-vocab])))
(rf/reg-sub :setup-step (fn [db _] (get-in db [:ui :setup-step])))

(rf/reg-sub
 :app-state
 :<- [:api-key]
 :<- [:active-profile-id]
 (fn [[api-key profile-id] _]
   (cond
     (nil? api-key) :needs-setup
     (nil? profile-id) :needs-setup
     :else :ready)))
```

**Step 4: Create views/app.cljs root component**

```clojure
(ns tutor.views.app
  (:require [re-frame.core :as rf]))

(defn root []
  (let [app-state @(rf/subscribe [:app-state])]
    (case app-state
      :needs-setup [:div.setup-container
                    [:h1 "Language Tutor"]
                    [:p "Setup coming soon..."]]
      :ready       [:div.app-container
                    [:p "App ready. Conversation UI coming soon..."]])))
```

**Step 5: Verify the app loads in browser**

Run: `npx shadow-cljs watch app`
Open: `http://localhost:9630` (shadow-cljs dashboard) then `http://localhost:8080`
Expected: See "Language Tutor / Setup coming soon..." rendered

**Step 6: Commit**

```bash
git add src/main/tutor/
git commit -m "feat: app-db schema, base events, subscriptions, and root view"
```

---

### Task 3: SM-2 Algorithm (Pure Functions + Tests)

**Files:**
- Create: `src/main/tutor/util/srs.cljs`
- Create: `src/test/tutor/util/srs_test.cljs`

**Step 1: Write failing tests for SM-2**

```clojure
(ns tutor.util.srs-test
  (:require [cljs.test :refer-macros [deftest is testing]]
            [tutor.util.srs :as srs]))

(deftest test-review-correct-first-time
  (testing "First correct review sets interval to 1 day"
    (let [word {:interval 0 :ease-factor 2.5 :repetitions 0}
          result (srs/review word 4)]
      (is (= 1 (:repetitions result)))
      (is (= 1 (:interval result)))
      (is (> (:ease-factor result) 2.0)))))

(deftest test-review-correct-second-time
  (testing "Second correct review sets interval to 6 days"
    (let [word {:interval 1 :ease-factor 2.5 :repetitions 1}
          result (srs/review word 4)]
      (is (= 2 (:repetitions result)))
      (is (= 6 (:interval result))))))

(deftest test-review-correct-third-time
  (testing "Third correct review multiplies interval by ease factor"
    (let [word {:interval 6 :ease-factor 2.5 :repetitions 2}
          result (srs/review word 4)]
      (is (= 3 (:repetitions result)))
      (is (= 15 (:interval result))))))

(deftest test-review-incorrect-resets
  (testing "Incorrect review resets repetitions and interval"
    (let [word {:interval 15 :ease-factor 2.5 :repetitions 3}
          result (srs/review word 2)]
      (is (= 0 (:repetitions result)))
      (is (= 1 (:interval result))))))

(deftest test-ease-factor-minimum
  (testing "Ease factor never drops below 1.3"
    (let [word {:interval 1 :ease-factor 1.3 :repetitions 1}
          result (srs/review word 3)]
      (is (>= (:ease-factor result) 1.3)))))

(deftest test-review-perfect-quality
  (testing "Perfect quality (5) increases ease factor"
    (let [word {:interval 1 :ease-factor 2.5 :repetitions 1}
          result (srs/review word 5)]
      (is (> (:ease-factor result) 2.5)))))

(deftest test-next-review-date
  (testing "next-review is computed from interval"
    (let [now (js/Date. 2026 1 15)
          word {:interval 0 :ease-factor 2.5 :repetitions 0}
          result (srs/review word 4 now)]
      (is (some? (:next-review result)))
      (is (some? (:last-reviewed result))))))

(deftest test-make-vocab-item
  (testing "Creates a new vocab item with SRS defaults"
    (let [item (srs/make-vocab-item {:word "食べる"
                                     :translation "to eat"
                                     :context "test"
                                     :language "Japanese"
                                     :profile-id "abc"})]
      (is (= "食べる" (:word item)))
      (is (= 0 (:repetitions item)))
      (is (= 2.5 (:ease-factor item)))
      (is (= 0 (:interval item)))
      (is (some? (:id item)))
      (is (some? (:first-seen item))))))

(deftest test-due-words
  (testing "Filters words that are due for review"
    (let [now (js/Date. 2026 1 15)
          past (js/Date. 2026 1 10)
          future (js/Date. 2026 1 20)
          words [{:word "a" :next-review past}
                 {:word "b" :next-review future}
                 {:word "c" :next-review now}]]
      (is (= 2 (count (srs/due-words words now)))))))
```

**Step 2: Run tests to verify they fail**

Run: `npx shadow-cljs compile test && npx karma start --single-run`
Expected: Compilation fails (namespace not found)

**Step 3: Implement srs.cljs**

```clojure
(ns tutor.util.srs)

(defn- compute-ease-factor [ease quality]
  (max 1.3
       (+ ease (- 0.1 (* (- 5 quality) (+ 0.08 (* (- 5 quality) 0.02)))))))

(defn review
  "Apply SM-2 algorithm to a vocabulary item. Returns updated item.
   quality: 0-5 (0=no recall, 5=perfect)"
  ([item quality] (review item quality (js/Date.)))
  ([item quality now]
   (let [correct? (>= quality 3)
         reps (if correct? (inc (:repetitions item)) 0)
         interval (if correct?
                    (case reps
                      1 1
                      2 6
                      (js/Math.round (* (:interval item) (:ease-factor item))))
                    1)
         ease (if correct?
                (compute-ease-factor (:ease-factor item) quality)
                (:ease-factor item))
         next-review (js/Date. (+ (.getTime now) (* interval 24 60 60 1000)))]
     (assoc item
            :repetitions reps
            :interval interval
            :ease-factor ease
            :last-reviewed now
            :next-review next-review))))

(defn make-vocab-item [{:keys [word translation context language profile-id]}]
  {:id (str (random-uuid))
   :profile-id profile-id
   :word word
   :translation translation
   :context (or context "")
   :language language
   :first-seen (js/Date.)
   :last-reviewed nil
   :next-review (js/Date.)
   :interval 0
   :ease-factor 2.5
   :repetitions 0})

(defn due-words
  "Return words that are due for review (next-review <= now)."
  ([words] (due-words words (js/Date.)))
  ([words now]
   (filter #(<= (.getTime (:next-review %)) (.getTime now)) words)))
```

**Step 4: Run tests to verify they pass**

Run: `npx shadow-cljs compile test && npx karma start --single-run`
Expected: All 8 tests pass

**Step 5: Commit**

```bash
git add src/main/tutor/util/srs.cljs src/test/tutor/util/srs_test.cljs
git commit -m "feat: SM-2 spaced repetition algorithm with tests"
```

---

### Task 4: System Prompt Assembly (Pure Functions + Tests)

**Files:**
- Create: `src/main/tutor/util/prompt.cljs`
- Create: `src/test/tutor/util/prompt_test.cljs`

**Step 1: Write failing tests**

```clojure
(ns tutor.util.prompt-test
  (:require [cljs.test :refer-macros [deftest is testing]]
            [tutor.util.prompt :as prompt]))

(deftest test-build-prompt-basic
  (testing "Builds prompt with language and unknown level"
    (let [profile {:language "Japanese" :system-prompt "" :user-level nil}
          result (prompt/build-system-prompt profile [])]
      (is (string? result))
      (is (re-find #"Japanese" result))
      (is (re-find #"[Aa]ssess" result)))))

(deftest test-build-prompt-with-level
  (testing "Includes known level"
    (let [profile {:language "Spanish" :system-prompt "" :user-level "B1"}
          result (prompt/build-system-prompt profile [])]
      (is (re-find #"B1" result))
      (is (nil? (re-find #"[Aa]ssess" result))))))

(deftest test-build-prompt-with-custom-instructions
  (testing "Includes user's custom prompt"
    (let [profile {:language "French"
                   :system-prompt "Focus on cooking vocabulary"
                   :user-level "A2"}
          result (prompt/build-system-prompt profile [])]
      (is (re-find #"cooking vocabulary" result)))))

(deftest test-build-prompt-with-due-words
  (testing "Includes due vocabulary words"
    (let [profile {:language "Japanese" :system-prompt "" :user-level "A1"}
          due [{:word "食べる" :translation "to eat" :context "お寿司を食べましたか"}
               {:word "飲む" :translation "to drink" :context ""}]
          result (prompt/build-system-prompt profile due)]
      (is (re-find #"食べる" result))
      (is (re-find #"飲む" result))
      (is (re-find #"to eat" result)))))

(deftest test-build-prompt-empty-due-words
  (testing "No due words section when list is empty"
    (let [profile {:language "Japanese" :system-prompt "" :user-level "A1"}
          result (prompt/build-system-prompt profile [])]
      (is (nil? (re-find #"due for.*review" result))))))
```

**Step 2: Run tests to verify they fail**

Run: `npx shadow-cljs compile test && npx karma start --single-run`
Expected: Fails (namespace not found)

**Step 3: Implement prompt.cljs**

```clojure
(ns tutor.util.prompt)

(defn- base-prompt [language]
  (str "You are a language tutor helping a student learn " language ". "
       "Converse naturally, correct mistakes gently, and teach new concepts "
       "as they arise. You have a blackboard visible to the student — use it "
       "actively to write words, grammar notes, conjugation tables, and examples."))

(defn- level-section [level]
  (if level
    (str "\n\nStudent's assessed level: " level ".")
    (str "\n\nStudent's level is unknown. Assess through natural conversation "
         "and call set_user_level once you have a sense of their ability.")))

(defn- custom-section [custom-prompt]
  (when (seq custom-prompt)
    (str "\n\n" custom-prompt)))

(defn- vocab-section [due-words]
  (when (seq due-words)
    (str "\n\nThese words are due for spaced repetition review. "
         "Weave them into conversation naturally — don't drill them:\n"
         (->> due-words
              (map (fn [{:keys [word translation context]}]
                     (str "- " word " (" translation ")"
                          (when (seq context) (str " — last seen in '" context "'")))))
              (clojure.string/join "\n")))))

(def tool-instructions
  (str "\n\nTool usage:"
       "\n- Use board_write/board_section to show content on the blackboard."
       "\n- Use board_clear to clear the board or a section."
       "\n- Use record_vocabulary when introducing words worth remembering."
       "\n- Use mark_reviewed when the student successfully uses a review word."
       "\n- Use set_user_level after assessing the student's proficiency."))

(defn build-system-prompt [profile due-words]
  (str (base-prompt (:language profile))
       (level-section (:user-level profile))
       (custom-section (:system-prompt profile))
       (vocab-section due-words)
       tool-instructions))
```

**Step 4: Run tests to verify they pass**

Run: `npx shadow-cljs compile test && npx karma start --single-run`
Expected: All 5 tests pass

**Step 5: Commit**

```bash
git add src/main/tutor/util/prompt.cljs src/test/tutor/util/prompt_test.cljs
git commit -m "feat: system prompt assembly with tests"
```

---

### Task 5: Tool Definitions

**Files:**
- Create: `src/main/tutor/util/tools.cljs`
- Create: `src/test/tutor/tools_test.cljs`

**Step 1: Write tests for tool definitions and response parsing**

```clojure
(ns tutor.tools-test
  (:require [cljs.test :refer-macros [deftest is testing]]
            [tutor.util.tools :as tools]))

(deftest test-tool-definitions-are-valid
  (testing "All tool definitions have required fields"
    (doseq [tool (tools/all-tool-definitions)]
      (is (= "function" (:type tool)) (str (:name tool) " missing type"))
      (is (string? (:name tool)) "missing name")
      (is (string? (:description tool)) (str (:name tool) " missing description"))
      (is (map? (:parameters tool)) (str (:name tool) " missing parameters")))))

(deftest test-tool-count
  (testing "Has all 6 built-in tools"
    (is (= 6 (count (tools/all-tool-definitions))))))

(deftest test-parse-function-call
  (testing "Parses function call from response output item"
    (let [item {:type "function_call"
                :name "record_vocabulary"
                :call_id "call_123"
                :arguments "{\"word\":\"食べる\",\"translation\":\"to eat\"}"}
          parsed (tools/parse-function-call item)]
      (is (= "record_vocabulary" (:name parsed)))
      (is (= "call_123" (:call-id parsed)))
      (is (= "食べる" (get-in parsed [:args :word]))))))
```

**Step 2: Run tests to verify they fail**

Run: `npx shadow-cljs compile test && npx karma start --single-run`
Expected: Fails

**Step 3: Implement tools.cljs**

```clojure
(ns tutor.util.tools)

(def board-write
  {:type "function"
   :name "board_write"
   :description "Write content to the blackboard visible to the student. Supports markdown for formatting tables, lists, headers, emphasis."
   :parameters {:type "object"
                :properties {:content {:type "string"
                                       :description "Markdown content to display"}
                             :section {:type "string"
                                       :description "Optional named section to append to"}}
                :required ["content"]}})

(def board-section
  {:type "function"
   :name "board_section"
   :description "Create or replace a named section on the blackboard. Use to organize content by topic."
   :parameters {:type "object"
                :properties {:name {:type "string"
                                    :description "Section name (e.g. 'conjugation', 'examples')"}
                             :content {:type "string"
                                       :description "Markdown content for this section"}}
                :required ["name" "content"]}})

(def board-clear
  {:type "function"
   :name "board_clear"
   :description "Clear the entire blackboard or a specific section."
   :parameters {:type "object"
                :properties {:section {:type "string"
                                       :description "Section name to clear. Omit to clear everything."}}}})

(def record-vocabulary
  {:type "function"
   :name "record_vocabulary"
   :description "Record a new word or phrase the student learned, asked about, or struggled with. Saves for spaced repetition review and displays on the blackboard."
   :parameters {:type "object"
                :properties {:word {:type "string"
                                    :description "Word or phrase in the target language"}
                             :translation {:type "string"
                                           :description "Translation in the student's native language"}
                             :context {:type "string"
                                       :description "Example sentence or context where it appeared"}}
                :required ["word" "translation"]}})

(def mark-reviewed
  {:type "function"
   :name "mark_reviewed"
   :description "Mark a vocabulary word as successfully reviewed during conversation. Call when the student correctly uses a word that was due for review."
   :parameters {:type "object"
                :properties {:word {:type "string"
                                    :description "The word that was reviewed"}
                             :quality {:type "integer"
                                       :description "Review quality 0-5. 5=perfect instant recall, 4=correct after thought, 3=correct with difficulty, 2=incorrect but remembered after hint, 1=barely remembered, 0=no recall"
                                       :minimum 0
                                       :maximum 5}}
                :required ["word" "quality"]}})

(def set-user-level
  {:type "function"
   :name "set_user_level"
   :description "Set the student's assessed language proficiency level. Call after evaluating their ability through conversation."
   :parameters {:type "object"
                :properties {:level {:type "string"
                                     :description "Proficiency level (e.g. A1, A2, B1, B2, C1, C2, or a free-form description)"}
                             :notes {:type "string"
                                     :description "Brief notes on strengths and weaknesses"}}
                :required ["level"]}})

(defn all-tool-definitions []
  [board-write board-section board-clear record-vocabulary mark-reviewed set-user-level])

(defn parse-function-call [output-item]
  {:name (:name output-item)
   :call-id (:call_id output-item)
   :args (js->clj (js/JSON.parse (:arguments output-item)) :keywordize-keys true)})
```

**Step 4: Run tests to verify they pass**

Run: `npx shadow-cljs compile test && npx karma start --single-run`
Expected: All 3 tests pass

**Step 5: Commit**

```bash
git add src/main/tutor/util/tools.cljs src/test/tutor/tools_test.cljs
git commit -m "feat: tool definitions for blackboard, vocabulary, and level assessment"
```

---

### Task 6: localStorage Persistence Effects

**Files:**
- Create: `src/main/tutor/fx/storage.cljs`

**Step 1: Implement localStorage effect handlers**

```clojure
(ns tutor.fx.storage
  (:require [re-frame.core :as rf]))

(def storage-key "tutor-state")

(defn save! [data]
  (.setItem js/localStorage storage-key (js/JSON.stringify (clj->js data))))

(defn load! []
  (when-let [raw (.getItem js/localStorage storage-key)]
    (js->clj (js/JSON.parse raw) :keywordize-keys true)))

(rf/reg-fx
 :storage/save
 (fn [data]
   (save! data)))

(rf/reg-cofx
 :storage/load
 (fn [coeffects _]
   (assoc coeffects :stored-state (load!))))
```

**Step 2: Update events.cljs to use storage**

Add to `tutor.events`:

```clojure
;; Load persisted state on initialize
(rf/reg-event-fx
 :initialize
 [(rf/inject-cofx :storage/load)]
 (fn [{:keys [stored-state]} _]
   (let [db (if stored-state
              (-> db/default-db
                  (assoc :global (or (:global stored-state) (:global db/default-db)))
                  (assoc :profiles (or (:profiles stored-state) {})))
              db/default-db)]
     {:db db})))

;; Persist after any profile/global change
(rf/reg-event-fx
 :persist!
 (fn [{:keys [db]} _]
   {:storage/save {:global (:global db)
                   :profiles (:profiles db)}}))
```

**Step 3: Verify manually**

Run: `npx shadow-cljs watch app`
Open browser console, run: `localStorage.setItem('tutor-state', JSON.stringify({global: {api_key: "test"}}))`
Refresh page, verify app reads the stored state.

**Step 4: Commit**

```bash
git add src/main/tutor/fx/storage.cljs src/main/tutor/events.cljs
git commit -m "feat: localStorage persistence for global settings and profiles"
```

---

### Task 7: IndexedDB Persistence for Vocabulary

**Files:**
- Create: `src/main/tutor/fx/idb.cljs`

**Step 1: Implement IndexedDB effect handlers using idb npm package**

```clojure
(ns tutor.fx.idb
  (:require [re-frame.core :as rf]
            ["idb" :as idb]))

(def db-name "tutor-vocab")
(def db-version 1)
(def store-name "vocabulary")

(defn open-db []
  (.openDB idb db-name db-version
           #js {:upgrade (fn [db]
                           (when-not (.contains (.-objectStoreNames db) store-name)
                             (let [store (.createObjectStore db store-name #js {:keyPath "id"})]
                               (.createIndex store "profile-id" "profile-id" #js {:unique false})
                               (.createIndex store "word" "word" #js {:unique false}))))}))

(defn- clj->idb [item]
  (clj->js (-> item
                (update :first-seen #(when % (.getTime %)))
                (update :last-reviewed #(when % (.getTime %)))
                (update :next-review #(when % (.getTime %))))))

(defn- idb->clj [raw]
  (let [item (js->clj raw :keywordize-keys true)]
    (-> item
        (update :first-seen #(when % (js/Date. %)))
        (update :last-reviewed #(when % (js/Date. %)))
        (update :next-review #(when % (js/Date. %))))))

(rf/reg-fx
 :idb/put
 (fn [{:keys [item on-success]}]
   (-> (open-db)
       (.then (fn [db]
                (-> (.put (.transaction db store-name "readwrite") store-name (clj->idb item))
                    (.then (fn [_]
                             (when on-success (rf/dispatch on-success))))))))))

(rf/reg-fx
 :idb/load-profile-vocab
 (fn [{:keys [profile-id on-success]}]
   (-> (open-db)
       (.then (fn [db]
                (let [tx (.transaction db store-name "readonly")
                      idx (.index (.-store tx) "profile-id")]
                  (.getAll idx profile-id))))
       (.then (fn [results]
                (let [items (mapv idb->clj (array-seq results))]
                  (rf/dispatch (conj on-success items))))))))
```

**Step 2: Add vocab events to events.cljs**

```clojure
(rf/reg-event-fx
 :vocab/load-for-profile
 (fn [{:keys [db]} [_ profile-id]]
   {:idb/load-profile-vocab {:profile-id profile-id
                              :on-success [:vocab/loaded profile-id]}}))

(rf/reg-event-db
 :vocab/loaded
 (fn [db [_ profile-id words]]
   (assoc-in db [:vocab :by-profile profile-id] words)))

(rf/reg-event-fx
 :vocab/save-word
 (fn [{:keys [db]} [_ word-data]]
   (let [profile-id (get-in db [:global :active-profile-id])
         item (srs/make-vocab-item (assoc word-data :profile-id profile-id))]
     {:db (-> db
              (update-in [:vocab :current-session] conj item)
              (update-in [:vocab :by-profile profile-id] conj item))
      :idb/put {:item item}})))
```

**Step 3: Commit**

```bash
git add src/main/tutor/fx/idb.cljs src/main/tutor/events.cljs
git commit -m "feat: IndexedDB persistence for vocabulary with profile indexing"
```

---

### Task 8: First-Time Setup UI

**Files:**
- Create: `src/main/tutor/views/setup.cljs`
- Modify: `src/main/tutor/events.cljs` (add profile creation events)
- Modify: `src/main/tutor/views/app.cljs` (wire up setup view)

**Step 1: Add profile creation events**

Add to `tutor.events`:

```clojure
(rf/reg-event-fx
 :setup/save-api-key
 (fn [{:keys [db]} [_ api-key]]
   {:db (assoc-in db [:global :api-key] api-key)
    :dispatch [:persist!]}))

(rf/reg-event-fx
 :setup/create-profile
 (fn [{:keys [db]} [_ {:keys [name language custom-prompt]}]]
   (let [id (str (random-uuid))
         profile {:id id
                  :name name
                  :api-key nil
                  :voice "marin"
                  :language language
                  :system-prompt (or custom-prompt "")
                  :mcp-servers []
                  :user-level nil
                  :created-at (.toISOString (js/Date.))}]
     {:db (-> db
              (assoc-in [:profiles id] profile)
              (assoc-in [:global :active-profile-id] id))
      :dispatch [:persist!]})))
```

**Step 2: Create setup.cljs**

```clojure
(ns tutor.views.setup
  (:require [reagent.core :as r]
            [re-frame.core :as rf]))

(defn api-key-step [on-next]
  (let [key-val (r/atom "")]
    (fn []
      [:div.setup-step
       [:h2 "Welcome to Language Tutor"]
       [:p.setup-desc "Enter your OpenAI API key to get started. "
        "Your key is stored locally in this browser and never sent anywhere except OpenAI."]
       [:div.field
        [:label.label "OpenAI API Key"]
        [:input {:type "password"
                 :placeholder "sk-..."
                 :value @key-val
                 :on-change #(reset! key-val (.. % -target -value))}]]
       [:button.primary {:on-click #(when (seq @key-val)
                                      (rf/dispatch [:setup/save-api-key @key-val])
                                      (on-next))
                         :disabled (empty? @key-val)}
        "Continue"]])))

(defn profile-step []
  (let [form (r/atom {:name "" :language "" :custom-prompt ""})]
    (fn []
      [:div.setup-step
       [:h2 "Create Your First Profile"]
       [:p.setup-desc "Each profile is a learning context — a language and goal."]
       [:div.field
        [:label.label "What are you learning?"]
        [:input {:type "text"
                 :placeholder "e.g., Japanese"
                 :value (:language @form)
                 :on-change #(swap! form assoc :language (.. % -target -value))}]]
       [:div.field
        [:label.label "Profile name"]
        [:input {:type "text"
                 :placeholder "e.g., Japanese Conversation"
                 :value (:name @form)
                 :on-change #(swap! form assoc :name (.. % -target -value))}]]
       [:div.field
        [:label.label "Any specific focus? (optional)"]
        [:textarea {:placeholder "e.g., Business vocabulary, casual speech, JLPT N3 prep..."
                    :value (:custom-prompt @form)
                    :on-change #(swap! form assoc :custom-prompt (.. % -target -value))}]]
       [:button.primary {:on-click #(when (and (seq (:name @form)) (seq (:language @form)))
                                      (rf/dispatch [:setup/create-profile @form]))
                         :disabled (or (empty? (:name @form)) (empty? (:language @form)))}
        "Start Learning"]])))

(defn setup-wizard []
  (let [step (r/atom :api-key)]
    (fn []
      [:div.setup-container
       (case @step
         :api-key [api-key-step #(reset! step :profile)]
         :profile [profile-step])])))
```

**Step 3: Add CSS for setup**

Append to `style.css`:

```css
.setup-container {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 100%;
  padding: 2rem;
}

.setup-step {
  max-width: 480px;
  width: 100%;
}

.setup-step h2 {
  font-size: 1.5rem;
  margin-bottom: 0.5rem;
}

.setup-desc {
  color: var(--text-muted);
  margin-bottom: 1.5rem;
  line-height: 1.5;
}

.field {
  margin-bottom: 1rem;
}

.setup-step .primary {
  margin-top: 1rem;
  width: 100%;
}

.setup-step .primary:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}
```

**Step 4: Wire up in app.cljs**

```clojure
(ns tutor.views.app
  (:require [re-frame.core :as rf]
            [tutor.views.setup :as setup]))

(defn root []
  (let [app-state @(rf/subscribe [:app-state])]
    (case app-state
      :needs-setup [setup/setup-wizard]
      :ready       [:div.app-container
                    [:p "Ready. Conversation UI coming next."]])))
```

**Step 5: Verify in browser**

Run: `npx shadow-cljs watch app`
Clear localStorage, refresh.
Expected: See setup wizard. Enter API key → continue → fill profile → "Start Learning" → see "Ready" message.

**Step 6: Commit**

```bash
git add src/main/tutor/views/setup.cljs src/main/tutor/views/app.cljs src/main/tutor/events.cljs resources/public/css/style.css
git commit -m "feat: first-time setup wizard with API key and profile creation"
```

---

### Task 9: WebRTC Connection Effect Handler

**Files:**
- Create: `src/main/tutor/fx/rtc.cljs`
- Modify: `src/main/tutor/events.cljs` (add connection events)

**Step 1: Implement rtc.cljs**

```clojure
(ns tutor.fx.rtc
  (:require [re-frame.core :as rf]))

(defn- fetch-ephemeral-token [api-key session-config]
  (-> (js/fetch "https://api.openai.com/v1/realtime/client_secrets"
                #js {:method "POST"
                     :headers #js {"Authorization" (str "Bearer " api-key)
                                   "Content-Type" "application/json"}
                     :body (js/JSON.stringify
                            (clj->js {:session (merge {:type "realtime"
                                                       :model "gpt-realtime"}
                                                      session-config)}))})
      (.then #(.json %))
      (.then #(.-value %))))

(defn- setup-peer-connection [ephemeral-token session-config on-event on-connected on-error]
  (let [pc (js/RTCPeerConnection.)
        audio-el (doto (js/document.createElement "audio")
                   (set! -autoplay true))]

    ;; Remote audio from model
    (set! (.-ontrack pc)
          (fn [e] (set! (.-srcObject audio-el) (aget (.-streams e) 0))))

    ;; Local mic input
    (-> (js/navigator.mediaDevices.getUserMedia #js {:audio true})
        (.then (fn [ms]
                 (.addTrack pc (.at (.getTracks ms) 0) ms)

                 ;; Data channel for events
                 (let [dc (.createDataChannel pc "oai-events")]
                   (set! (.-onopen dc)
                         (fn [_]
                           ;; Send session config once channel is open
                           (.send dc (js/JSON.stringify
                                      (clj->js {:type "session.update"
                                                 :session session-config})))
                           (on-connected pc dc audio-el)))

                   (set! (.-onmessage dc)
                         (fn [e]
                           (let [event (js->clj (js/JSON.parse (.-data e))
                                                :keywordize-keys true)]
                             (on-event event)))))

                 ;; SDP exchange
                 (-> (.createOffer pc)
                     (.then (fn [offer]
                              (.setLocalDescription pc offer)
                              (js/fetch "https://api.openai.com/v1/realtime/calls"
                                        #js {:method "POST"
                                             :body (.-sdp offer)
                                             :headers #js {"Authorization" (str "Bearer " ephemeral-token)
                                                           "Content-Type" "application/sdp"}})))
                     (.then #(.text %))
                     (.then (fn [sdp]
                              (.setRemoteDescription pc #js {:type "answer" :sdp sdp}))))))
        (.catch on-error))))

(rf/reg-fx
 :rtc/connect
 (fn [{:keys [api-key session-config]}]
   (-> (fetch-ephemeral-token api-key session-config)
       (.then (fn [token]
                (setup-peer-connection
                 token
                 session-config
                 (fn [event] (rf/dispatch [:rtc/server-event event]))
                 (fn [pc dc audio-el] (rf/dispatch [:rtc/connected pc dc audio-el]))
                 (fn [err] (rf/dispatch [:rtc/error (str err)])))))
       (.catch (fn [err] (rf/dispatch [:rtc/error (str err)]))))))

(rf/reg-fx
 :rtc/send
 (fn [{:keys [dc event]}]
   (when dc
     (.send dc (js/JSON.stringify (clj->js event))))))

(rf/reg-fx
 :rtc/disconnect
 (fn [{:keys [pc dc audio-el]}]
   (when dc (.close dc))
   (when audio-el
     (when-let [src (.-srcObject audio-el)]
       (doseq [track (.getTracks src)] (.stop track)))
     (.remove audio-el))
   (when pc (.close pc))))
```

**Step 2: Add connection events to events.cljs**

```clojure
(rf/reg-event-fx
 :connect
 (fn [{:keys [db]} _]
   (let [profile (get-in db [:profiles (get-in db [:global :active-profile-id])])
         api-key (or (:api-key profile) (get-in db [:global :api-key]))
         due (srs/due-words (get-in db [:vocab :by-profile (:id profile)] []))
         instructions (prompt/build-system-prompt profile due)
         session-config {:type "realtime"
                         :model "gpt-realtime"
                         :output_modalities ["audio"]
                         :audio {:output {:voice (:voice profile)}
                                 :input {:turn_detection {:type "semantic_vad"}}}
                         :instructions instructions
                         :tools (tools/all-tool-definitions)
                         :tool_choice "auto"}
         session-config (if (seq (:mcp-servers profile))
                          (assoc session-config
                                 :mcp_servers (mapv (fn [url] {:url url})
                                                    (:mcp-servers profile)))
                          session-config)]
     {:db (assoc-in db [:session :status] :connecting)
      :rtc/connect {:api-key api-key
                    :session-config session-config}})))

(rf/reg-event-db
 :rtc/connected
 (fn [db [_ pc dc audio-el]]
   (-> db
       (assoc :session {:status :connected :pc pc :dc dc :audio-el audio-el :error nil})
       (assoc :conversation {:items [] :is-speaking false :is-responding false})
       (assoc-in [:board :sections] [])
       (assoc-in [:vocab :current-session] []))))

(rf/reg-event-db
 :rtc/error
 (fn [db [_ error-msg]]
   (-> db
       (assoc-in [:session :status] :error)
       (assoc-in [:session :error] error-msg))))

(rf/reg-event-fx
 :disconnect
 (fn [{:keys [db]} _]
   {:db (assoc db :session {:status :disconnected :pc nil :dc nil :error nil})
    :rtc/disconnect {:pc (get-in db [:session :pc])
                     :dc (get-in db [:session :dc])
                     :audio-el (get-in db [:session :audio-el])}}))
```

**Step 3: Commit**

```bash
git add src/main/tutor/fx/rtc.cljs src/main/tutor/events.cljs
git commit -m "feat: WebRTC connection effect handler with ephemeral token flow"
```

---

### Task 10: Server Event Dispatcher & Tool Call Handler

**Files:**
- Modify: `src/main/tutor/events.cljs`

**Step 1: Add server event dispatcher and all tool call handlers**

```clojure
;; -- Server Event Dispatcher --

(rf/reg-event-fx
 :rtc/server-event
 (fn [{:keys [db]} [_ event]]
   (case (:type event)
     "session.created"                          {:dispatch [:session-ready event]}
     "session.updated"                          {:dispatch [:session-ready event]}
     "input_audio_buffer.speech_started"        {:db (assoc-in db [:conversation :is-speaking] true)}
     "input_audio_buffer.speech_stopped"        {:db (assoc-in db [:conversation :is-speaking] false)}
     "response.created"                         {:db (assoc-in db [:conversation :is-responding] true)}
     "response.output_audio_transcript.delta"   {:dispatch [:transcript-delta event]}
     "response.done"                            {:dispatch [:response-done event]}
     "error"                                    {:dispatch [:rtc/error (get-in event [:error :message] "Unknown error")]}
     ;; default: ignore unhandled events
     {})))

(rf/reg-event-db
 :session-ready
 (fn [db _] db))  ;; session is already :connected, nothing to update

(rf/reg-event-db
 :transcript-delta
 (fn [db [_ event]]
   (let [items (get-in db [:conversation :items])
         delta (:delta event)]
     (if (and (seq items) (= :assistant (:role (peek items))))
       ;; Append to existing assistant item
       (update-in db [:conversation :items (dec (count items)) :transcript] str delta)
       ;; Create new assistant item
       (update-in db [:conversation :items] conj
                  {:id (str (random-uuid))
                   :role :assistant
                   :transcript (or delta "")
                   :timestamp (js/Date.)})))))

(rf/reg-event-fx
 :response-done
 (fn [{:keys [db]} [_ event]]
   (let [db (assoc-in db [:conversation :is-responding] false)
         outputs (get-in event [:response :output] [])
         fn-calls (filter #(= "function_call" (:type %)) outputs)
         ;; Add user transcript from input_audio_transcription if present
         ;; (the response.done includes final transcripts)
         ]
     (if (seq fn-calls)
       {:db db
        :dispatch-n (mapv (fn [fc] [:handle-tool-call (tools/parse-function-call fc)]) fn-calls)}
       {:db db}))))

;; -- Tool Call Handlers --

(rf/reg-event-fx
 :handle-tool-call
 (fn [{:keys [db]} [_ {:keys [name call-id args]}]]
   (case name
     "board_write"        {:dispatch [:board/write args call-id]}
     "board_section"      {:dispatch [:board/section args call-id]}
     "board_clear"        {:dispatch [:board/clear args call-id]}
     "record_vocabulary"  {:dispatch [:vocab/record args call-id]}
     "mark_reviewed"      {:dispatch [:vocab/mark-reviewed args call-id]}
     "set_user_level"     {:dispatch [:level/set args call-id]}
     ;; Unknown tool — send empty output so model continues
     {:rtc/send {:dc (get-in db [:session :dc])
                 :event {:type "conversation.item.create"
                         :item {:type "function_call_output"
                                :call_id call-id
                                :output "{}"}}}})))

;; Helper to send function output and trigger next response
(defn send-tool-result [db call-id output]
  {:rtc/send {:dc (get-in db [:session :dc])
              :event {:type "conversation.item.create"
                      :item {:type "function_call_output"
                             :call_id call-id
                             :output (js/JSON.stringify (clj->js output))}}}
   :dispatch-later [{:ms 50 :dispatch [:request-response]}]})

(rf/reg-event-fx
 :request-response
 (fn [{:keys [db]} _]
   {:rtc/send {:dc (get-in db [:session :dc])
               :event {:type "response.create"}}}))

;; -- Board Tools --

(rf/reg-event-fx
 :board/write
 (fn [{:keys [db]} [_ {:keys [content section]} call-id]]
   (let [sections (get-in db [:board :sections])
         db (if section
              ;; Append to existing section or create new
              (let [idx (some (fn [[i s]] (when (= section (:name s)) i))
                             (map-indexed vector sections))]
                (if idx
                  (update-in db [:board :sections idx :content] str "\n\n" content)
                  (update-in db [:board :sections] conj {:name section :content content})))
              ;; Append as unnamed section
              (update-in db [:board :sections] conj {:name nil :content content}))]
     (merge {:db db} (send-tool-result db call-id {:status "ok"})))))

(rf/reg-event-fx
 :board/section
 (fn [{:keys [db]} [_ {:keys [name content]} call-id]]
   (let [sections (get-in db [:board :sections])
         idx (some (fn [[i s]] (when (= name (:name s)) i))
                   (map-indexed vector sections))
         db (if idx
              (assoc-in db [:board :sections idx] {:name name :content content})
              (update-in db [:board :sections] conj {:name name :content content}))]
     (merge {:db db} (send-tool-result db call-id {:status "ok"})))))

(rf/reg-event-fx
 :board/clear
 (fn [{:keys [db]} [_ {:keys [section]} call-id]]
   (let [db (if section
              (update-in db [:board :sections]
                         (fn [ss] (vec (remove #(= section (:name %)) ss))))
              (assoc-in db [:board :sections] []))]
     (merge {:db db} (send-tool-result db call-id {:status "ok"})))))

;; -- Vocabulary Tools --

(rf/reg-event-fx
 :vocab/record
 (fn [{:keys [db]} [_ {:keys [word translation context]} call-id]]
   (let [profile-id (get-in db [:global :active-profile-id])
         profile (get-in db [:profiles profile-id])
         item (srs/make-vocab-item {:word word
                                    :translation translation
                                    :context (or context "")
                                    :language (:language profile)
                                    :profile-id profile-id})]
     (merge
      {:db (-> db
               (update-in [:vocab :current-session] conj item)
               (update-in [:vocab :by-profile profile-id] conj item))
       :idb/put {:item item}}
      (send-tool-result db call-id {:status "ok" :word word})))))

(rf/reg-event-fx
 :vocab/mark-reviewed
 (fn [{:keys [db]} [_ {:keys [word quality]} call-id]]
   (let [profile-id (get-in db [:global :active-profile-id])
         words (get-in db [:vocab :by-profile profile-id] [])
         idx (some (fn [[i w]] (when (= word (:word w)) i))
                   (map-indexed vector words))]
     (if idx
       (let [updated (srs/review (nth words idx) quality)]
         (merge
          {:db (assoc-in db [:vocab :by-profile profile-id idx] updated)
           :idb/put {:item updated}}
          (send-tool-result db call-id {:status "ok" :next-review (str (:next-review updated))})))
       (merge {} (send-tool-result db call-id {:status "word_not_found"}))))))

;; -- Level Tool --

(rf/reg-event-fx
 :level/set
 (fn [{:keys [db]} [_ {:keys [level notes]} call-id]]
   (let [profile-id (get-in db [:global :active-profile-id])]
     (merge
      {:db (assoc-in db [:profiles profile-id :user-level] level)
       :dispatch [:persist!]}
      (send-tool-result db call-id {:status "ok" :level level})))))
```

**Step 2: Commit**

```bash
git add src/main/tutor/events.cljs
git commit -m "feat: server event dispatcher with tool call handlers for board, vocab, and level"
```

---

### Task 11: Conversation UI (Voice State + Transcript)

**Files:**
- Create: `src/main/tutor/views/conversation.cljs`
- Modify: `src/main/tutor/views/app.cljs`
- Modify: `resources/public/css/style.css`

**Step 1: Create conversation.cljs**

```clojure
(ns tutor.views.conversation
  (:require [re-frame.core :as rf]))

(defn pulse-indicator []
  (let [status @(rf/subscribe [:session-status])
        speaking @(rf/subscribe [:is-speaking])
        responding @(rf/subscribe [:is-responding])]
    (let [css-class (cond
                      speaking "pulse speaking"
                      responding "pulse responding"
                      (= :connected status) "pulse idle"
                      :else "pulse off")
          label (cond
                  speaking "You're speaking..."
                  responding "Speaking..."
                  (= :connected status) "Listening..."
                  (= :connecting status) "Connecting..."
                  :else "")]
      [:div.voice-state
       [:div {:class css-class}]
       [:span.voice-label label]])))

(defn transcript-display []
  (let [items @(rf/subscribe [:conversation-items])]
    [:div.transcript
     (for [item (take-last 4 items)]
       ^{:key (:id item)}
       [:div {:class (str "transcript-item " (name (:role item)))}
        [:span.transcript-text (:transcript item)]])]))

(defn connect-button []
  (let [status @(rf/subscribe [:session-status])
        error (get @(rf/subscribe [:session]) :error)]
    [:div.connect-area
     (case status
       :disconnected [:div
                      [:button.primary {:on-click #(rf/dispatch [:connect])}
                       "Start Conversation"]
                      (when error
                        [:p.error-msg error])]
       :connecting   [:button.primary {:disabled true} "Connecting..."]
       :connected    [:button.secondary {:on-click #(rf/dispatch [:disconnect])}
                      "End Conversation"]
       :error        [:div
                      [:p.error-msg error]
                      [:button.primary {:on-click #(rf/dispatch [:connect])}
                       "Retry"]])]))

(defn conversation-panel []
  [:div.conversation-panel
   [pulse-indicator]
   [transcript-display]
   [connect-button]])
```

**Step 2: Add CSS for conversation panel**

Append to `style.css`:

```css
/* Main app layout */
.app-container {
  display: grid;
  grid-template-rows: auto 1fr auto;
  grid-template-columns: 1fr 1fr;
  height: 100%;
}

.top-bar {
  grid-column: 1 / -1;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0.75rem 1.5rem;
  border-bottom: 1px solid var(--border);
  background: var(--bg-surface);
}

.top-bar-left, .top-bar-right {
  display: flex;
  align-items: center;
  gap: 0.75rem;
}

/* Conversation panel (left) */
.conversation-panel {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2rem;
  padding: 2rem;
}

.voice-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 1rem;
}

.pulse {
  width: 120px;
  height: 120px;
  border-radius: 50%;
  transition: all 0.3s ease;
}

.pulse.off {
  background: var(--bg-elevated);
  opacity: 0.3;
}

.pulse.idle {
  background: var(--accent-soft);
  animation: pulse-idle 3s ease-in-out infinite;
}

.pulse.speaking {
  background: var(--success);
  animation: pulse-active 0.6s ease-in-out infinite;
}

.pulse.responding {
  background: var(--accent);
  animation: pulse-active 0.8s ease-in-out infinite;
}

@keyframes pulse-idle {
  0%, 100% { transform: scale(1); opacity: 0.6; }
  50% { transform: scale(1.05); opacity: 0.8; }
}

@keyframes pulse-active {
  0%, 100% { transform: scale(1); }
  50% { transform: scale(1.15); }
}

.voice-label {
  color: var(--text-muted);
  font-size: 0.9rem;
}

/* Transcript */
.transcript {
  width: 100%;
  max-width: 400px;
  min-height: 100px;
}

.transcript-item {
  padding: 0.4rem 0;
  font-size: 0.9rem;
  line-height: 1.4;
  opacity: 0.7;
  animation: fade-in 0.3s ease;
}

.transcript-item.assistant { color: var(--text); }
.transcript-item.user { color: var(--text-muted); font-style: italic; }

@keyframes fade-in {
  from { opacity: 0; transform: translateY(8px); }
  to { opacity: 0.7; transform: translateY(0); }
}

.connect-area {
  text-align: center;
}

.error-msg {
  color: var(--accent);
  font-size: 0.85rem;
  margin-top: 0.5rem;
}
```

**Step 3: Wire into app.cljs (partial — blackboard and top bar come in next tasks)**

```clojure
(ns tutor.views.app
  (:require [re-frame.core :as rf]
            [tutor.views.setup :as setup]
            [tutor.views.conversation :as conversation]))

(defn top-bar []
  (let [profile @(rf/subscribe [:active-profile])]
    [:div.top-bar
     [:div.top-bar-left
      [:span (:name profile)]]
     [:div.top-bar-right
      [:button.secondary {:on-click #(rf/dispatch [:set-ui :show-settings true])} "Settings"]
      [:button.secondary {:on-click #(rf/dispatch [:set-ui :show-vocab true])} "Vocab"]]]))

(defn root []
  (let [app-state @(rf/subscribe [:app-state])]
    (case app-state
      :needs-setup [setup/setup-wizard]
      :ready       [:div.app-container
                    [top-bar]
                    [conversation/conversation-panel]
                    [:div.blackboard-panel
                     [:p {:style {:padding "2rem" :color "var(--text-muted)"}}
                      "Blackboard coming next..."]]])))
```

**Step 4: Verify in browser**

Run: `npx shadow-cljs watch app`
Expected: After setup, see two-column layout with pulse indicator, "Start Conversation" button, and placeholder blackboard.

**Step 5: Commit**

```bash
git add src/main/tutor/views/conversation.cljs src/main/tutor/views/app.cljs resources/public/css/style.css
git commit -m "feat: conversation UI with voice state indicator and transcript display"
```

---

### Task 12: Blackboard Panel

**Files:**
- Create: `src/main/tutor/views/blackboard.cljs`
- Modify: `src/main/tutor/views/app.cljs`
- Modify: `resources/public/css/style.css`

**Step 1: Create blackboard.cljs with markdown rendering**

```clojure
(ns tutor.views.blackboard
  (:require [re-frame.core :as rf]
            ["markdown-it" :as MarkdownIt]))

(defonce md (MarkdownIt.))

(defn render-markdown [content]
  [:div.md-content
   {:dangerouslySetInnerHTML {:__html (.render md (or content ""))}}])

(defn board-section-view [{:keys [name content]}]
  [:div.board-section
   (when name [:h3.section-heading name])
   [render-markdown content]])

(defn blackboard-panel []
  (let [sections @(rf/subscribe [:board-sections])]
    [:div.blackboard-panel
     [:div.board-header
      [:h2 "Blackboard"]]
     [:div.board-content
      (if (seq sections)
        (for [[idx section] (map-indexed vector sections)]
          ^{:key idx}
          [board-section-view section])
        [:p.board-empty "The board is empty. Start a conversation and your tutor will write here."])]]))
```

**Step 2: Add CSS for blackboard**

Append to `style.css`:

```css
/* Blackboard panel (right) */
.blackboard-panel {
  border-left: 1px solid var(--border);
  background: var(--bg-surface);
  display: flex;
  flex-direction: column;
  overflow-y: auto;
}

.board-header {
  padding: 1rem 1.5rem;
  border-bottom: 1px solid var(--border);
}

.board-header h2 {
  font-size: 1.1rem;
  font-weight: 600;
}

.board-content {
  padding: 1rem 1.5rem;
  flex: 1;
  overflow-y: auto;
}

.board-empty {
  color: var(--text-muted);
  font-style: italic;
  text-align: center;
  margin-top: 3rem;
}

.board-section {
  margin-bottom: 1.5rem;
  padding-bottom: 1rem;
  border-bottom: 1px solid var(--border);
}

.board-section:last-child { border-bottom: none; }

.section-heading {
  font-size: 0.9rem;
  text-transform: uppercase;
  letter-spacing: 0.05em;
  color: var(--accent);
  margin-bottom: 0.5rem;
}

/* Markdown content styling */
.md-content { line-height: 1.6; }
.md-content h1, .md-content h2, .md-content h3 { margin: 0.5rem 0; }
.md-content p { margin: 0.3rem 0; }
.md-content ul, .md-content ol { padding-left: 1.5rem; }
.md-content table { border-collapse: collapse; width: 100%; margin: 0.5rem 0; }
.md-content th, .md-content td {
  border: 1px solid var(--border);
  padding: 0.4rem 0.6rem;
  text-align: left;
}
.md-content th { background: var(--bg-elevated); }
.md-content code {
  background: var(--bg-elevated);
  padding: 0.1rem 0.3rem;
  border-radius: 3px;
  font-size: 0.9em;
}
.md-content pre code {
  display: block;
  padding: 0.75rem;
  overflow-x: auto;
}

/* Bottom bar spanning both columns */
.bottom-bar {
  grid-column: 1 / -1;
  display: flex;
  justify-content: center;
  padding: 1rem;
  border-top: 1px solid var(--border);
  background: var(--bg-surface);
}

/* Responsive: stack on narrow screens */
@media (max-width: 768px) {
  .app-container {
    grid-template-columns: 1fr;
  }
  .blackboard-panel {
    border-left: none;
    border-top: 1px solid var(--border);
    max-height: 40vh;
  }
}
```

**Step 3: Update app.cljs to use blackboard and reorganize layout**

```clojure
(ns tutor.views.app
  (:require [re-frame.core :as rf]
            [tutor.views.setup :as setup]
            [tutor.views.conversation :as conversation]
            [tutor.views.blackboard :as blackboard]))

(defn top-bar []
  (let [profile @(rf/subscribe [:active-profile])]
    [:div.top-bar
     [:div.top-bar-left
      [:span (:name profile)]]
     [:div.top-bar-right
      [:button.secondary {:on-click #(rf/dispatch [:set-ui :show-settings true])} "Settings"]
      [:button.secondary {:on-click #(rf/dispatch [:set-ui :show-vocab true])} "Vocab"]]]))

(defn bottom-bar []
  (let [status @(rf/subscribe [:session-status])]
    [:div.bottom-bar
     (case status
       :disconnected [:button.primary {:on-click #(rf/dispatch [:connect])} "Start Conversation"]
       :connecting   [:button.primary {:disabled true} "Connecting..."]
       :connected    [:button.secondary {:on-click #(rf/dispatch [:disconnect])} "End Conversation"]
       :error        [:button.primary {:on-click #(rf/dispatch [:connect])} "Retry"])]))

(defn root []
  (let [app-state @(rf/subscribe [:app-state])]
    (case app-state
      :needs-setup [setup/setup-wizard]
      :ready       [:div.app-container
                    [top-bar]
                    [conversation/conversation-panel]
                    [blackboard/blackboard-panel]
                    [bottom-bar]])))
```

**Step 4: Verify in browser**

Expected: Two-column layout — voice state left, blackboard right, connect button bottom.

**Step 5: Commit**

```bash
git add src/main/tutor/views/blackboard.cljs src/main/tutor/views/app.cljs resources/public/css/style.css
git commit -m "feat: blackboard panel with markdown rendering"
```

---

### Task 13: Settings Panel

**Files:**
- Create: `src/main/tutor/views/settings.cljs`
- Modify: `src/main/tutor/events.cljs` (profile update events)
- Modify: `src/main/tutor/views/app.cljs`
- Modify: `resources/public/css/style.css`

**Step 1: Add profile/settings events**

```clojure
(rf/reg-event-fx
 :profile/update
 (fn [{:keys [db]} [_ profile-id key value]]
   {:db (assoc-in db [:profiles profile-id key] value)
    :dispatch [:persist!]}))

(rf/reg-event-fx
 :profile/delete
 (fn [{:keys [db]} [_ profile-id]]
   (let [profiles (dissoc (:profiles db) profile-id)
         new-active (when (= profile-id (get-in db [:global :active-profile-id]))
                      (first (keys profiles)))]
     {:db (-> db
              (assoc :profiles profiles)
              (cond-> new-active (assoc-in [:global :active-profile-id] new-active)))
      :dispatch [:persist!]})))

(rf/reg-event-fx
 :profile/switch
 (fn [{:keys [db]} [_ profile-id]]
   {:db (assoc-in db [:global :active-profile-id] profile-id)
    :dispatch-n [[:persist!]
                 [:disconnect]
                 [:vocab/load-for-profile profile-id]]}))

(rf/reg-event-fx
 :global/update-api-key
 (fn [{:keys [db]} [_ key]]
   {:db (assoc-in db [:global :api-key] key)
    :dispatch [:persist!]}))
```

**Step 2: Create settings.cljs**

```clojure
(ns tutor.views.settings
  (:require [reagent.core :as r]
            [re-frame.core :as rf]))

(def voice-options
  ["alloy" "ash" "ballad" "coral" "echo" "sage" "shimmer" "verse" "marin" "cedar"])

(defn mcp-server-list [servers on-change]
  (let [new-url (r/atom "")]
    (fn [servers on-change]
      [:div.mcp-servers
       [:label.label "MCP Server URLs"]
       (for [[idx url] (map-indexed vector servers)]
         ^{:key idx}
         [:div.mcp-row
          [:span.mcp-url url]
          [:button.secondary.small
           {:on-click #(on-change (vec (concat (subvec servers 0 idx)
                                               (subvec servers (inc idx)))))}
           "x"]])
       [:div.mcp-add
        [:input {:type "text"
                 :placeholder "https://your-mcp-server.example.com"
                 :value @new-url
                 :on-change #(reset! new-url (.. % -target -value))}]
        [:button.secondary {:on-click #(when (seq @new-url)
                                         (on-change (conj servers @new-url))
                                         (reset! new-url ""))}
         "Add"]]])))

(defn profile-editor [profile-id]
  (let [profile @(rf/subscribe [:profiles])
        p (get profile profile-id)]
    (when p
      [:div.profile-editor
       [:h3 (:name p)]
       [:div.field
        [:label.label "Profile Name"]
        [:input {:value (:name p)
                 :on-change #(rf/dispatch [:profile/update profile-id :name (.. % -target -value)])}]]
       [:div.field
        [:label.label "Language"]
        [:input {:value (:language p)
                 :on-change #(rf/dispatch [:profile/update profile-id :language (.. % -target -value)])}]]
       [:div.field
        [:label.label "Voice"]
        [:select {:value (:voice p)
                  :on-change #(rf/dispatch [:profile/update profile-id :voice (.. % -target -value)])}
         (for [v voice-options]
           ^{:key v} [:option {:value v} v])]]
       [:div.field
        [:label.label "Custom Instructions"]
        [:textarea {:value (:system-prompt p)
                    :on-change #(rf/dispatch [:profile/update profile-id :system-prompt (.. % -target -value)])}]]
       [:div.field
        [:label.label "API Key Override (optional)"]
        [:input {:type "password"
                 :placeholder "Uses global key if empty"
                 :value (or (:api-key p) "")
                 :on-change #(let [v (.. % -target -value)]
                               (rf/dispatch [:profile/update profile-id :api-key
                                             (when (seq v) v)]))}]]
       [mcp-server-list
        (:mcp-servers p)
        #(rf/dispatch [:profile/update profile-id :mcp-servers %])]
       (when (:user-level p)
         [:div.field
          [:label.label "Assessed Level"]
          [:span (:user-level p)]])])))

(defn settings-modal []
  (let [show @(rf/subscribe [:show-settings])
        profiles @(rf/subscribe [:profiles])
        active-id @(rf/subscribe [:active-profile-id])
        global @(rf/subscribe [:global])
        editing (r/atom active-id)]
    (when show
      (fn []
        [:div.modal-overlay {:on-click #(rf/dispatch [:set-ui :show-settings false])}
         [:div.modal {:on-click #(.stopPropagation %)}
          [:div.modal-header
           [:h2 "Settings"]
           [:button.secondary {:on-click #(rf/dispatch [:set-ui :show-settings false])} "Close"]]
          [:div.modal-body
           [:div.field
            [:label.label "Global API Key"]
            [:input {:type "password"
                     :value (:api-key global)
                     :on-change #(rf/dispatch [:global/update-api-key (.. % -target -value)])}]]
           [:hr]
           [:h3 "Profiles"]
           [:div.profile-tabs
            (for [[id p] profiles]
              ^{:key id}
              [:button {:class (str "secondary " (when (= id @editing) "active"))
                        :on-click #(reset! editing id)}
               (:name p)])
            [:button.secondary
             {:on-click #(rf/dispatch [:setup/create-profile
                                       {:name "New Profile" :language ""}])}
             "+"]]
           (when @editing
             [profile-editor @editing])
           [:div.profile-actions
            [:button.secondary
             {:on-click #(when (not= @editing active-id)
                           (rf/dispatch [:profile/switch @editing]))}
             "Switch to This Profile"]
            [:button.secondary.danger
             {:on-click #(when (> (count profiles) 1)
                           (rf/dispatch [:profile/delete @editing])
                           (reset! editing (first (keys (dissoc profiles @editing)))))}
             "Delete Profile"]]]]]))))
```

**Step 3: Add CSS for modal and settings**

Append to `style.css`:

```css
/* Modal */
.modal-overlay {
  position: fixed;
  inset: 0;
  background: rgba(0,0,0,0.6);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 100;
}

.modal {
  background: var(--bg);
  border: 1px solid var(--border);
  border-radius: var(--radius);
  max-width: 600px;
  width: 90%;
  max-height: 85vh;
  overflow-y: auto;
}

.modal-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 1rem 1.5rem;
  border-bottom: 1px solid var(--border);
}

.modal-body {
  padding: 1.5rem;
}

.modal-body hr {
  border: none;
  border-top: 1px solid var(--border);
  margin: 1.5rem 0;
}

.profile-tabs {
  display: flex;
  gap: 0.5rem;
  flex-wrap: wrap;
  margin-bottom: 1rem;
}

.profile-tabs button.active {
  background: var(--accent-soft);
  border-color: var(--accent);
}

.profile-editor { margin-top: 1rem; }

.profile-actions {
  display: flex;
  gap: 0.5rem;
  margin-top: 1.5rem;
  padding-top: 1rem;
  border-top: 1px solid var(--border);
}

button.danger { color: var(--accent); }
button.small { padding: 0.25rem 0.5rem; font-size: 0.8rem; }

.mcp-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0.3rem 0;
}

.mcp-url {
  font-size: 0.85rem;
  color: var(--text-muted);
  font-family: monospace;
}

.mcp-add {
  display: flex;
  gap: 0.5rem;
  margin-top: 0.5rem;
}

.mcp-add input { flex: 1; }
```

**Step 4: Wire settings modal into app.cljs**

Add `[tutor.views.settings :as settings]` to requires, and add `[settings/settings-modal]` inside the `:ready` branch of `root`.

**Step 5: Verify in browser**

Expected: Click "Settings" → modal opens. Can edit global key, switch between profiles, create new profiles, edit voice/language/prompt/MCP servers.

**Step 6: Commit**

```bash
git add src/main/tutor/views/settings.cljs src/main/tutor/events.cljs src/main/tutor/views/app.cljs resources/public/css/style.css
git commit -m "feat: settings modal with profile management and MCP configuration"
```

---

### Task 14: Vocabulary Panel

**Files:**
- Create: `src/main/tutor/views/vocab.cljs`
- Modify: `src/main/tutor/views/app.cljs`
- Modify: `resources/public/css/style.css`

**Step 1: Create vocab.cljs**

```clojure
(ns tutor.views.vocab
  (:require [re-frame.core :as rf]
            [reagent.core :as r]))

(defn srs-status-label [{:keys [repetitions interval]}]
  (cond
    (= 0 repetitions) "new"
    (<= interval 6) "learning"
    :else "mature"))

(defn word-card [{:keys [word translation context]} & {:keys [show-srs]}]
  [:div.word-card
   [:div.word-main
    [:span.word-target word]
    [:span.word-translation translation]]
   (when (seq context)
     [:div.word-context context])
   (when show-srs
     [:span {:class (str "srs-badge " (srs-status-label show-srs))}
      (srs-status-label show-srs)])])

(defn vocab-panel []
  (let [show @(rf/subscribe [:show-vocab])
        current @(rf/subscribe [:vocab-current-session])
        profile-id @(rf/subscribe [:active-profile-id])
        all-words (get @(rf/subscribe [:vocab-for-profile]) profile-id [])
        search (r/atom "")]
    (when show
      (fn []
        (let [filtered (if (seq @search)
                         (filter #(or (clojure.string/includes? (:word %) @search)
                                      (clojure.string/includes? (:translation %) @search))
                                 all-words)
                         all-words)]
          [:div.vocab-overlay {:on-click #(rf/dispatch [:set-ui :show-vocab false])}
           [:div.vocab-sidebar {:on-click #(.stopPropagation %)}
            [:div.vocab-header
             [:h2 "Vocabulary"]
             [:button.secondary {:on-click #(rf/dispatch [:set-ui :show-vocab false])} "Close"]]
            (when (seq current)
              [:div.vocab-section
               [:h3 "This Session"]
               (for [w current]
                 ^{:key (:id w)}
                 [word-card w])])
            [:div.vocab-section
             [:h3 (str "All Words (" (count all-words) ")")]
             [:input.vocab-search
              {:placeholder "Search..."
               :value @search
               :on-change #(reset! search (.. % -target -value))}]
             (for [w (sort-by :first-seen > filtered)]
               ^{:key (:id w)}
               [word-card w :show-srs w])]]])))))
```

**Step 2: Add CSS for vocab panel**

Append to `style.css`:

```css
/* Vocab sidebar */
.vocab-overlay {
  position: fixed;
  inset: 0;
  background: rgba(0,0,0,0.4);
  z-index: 90;
}

.vocab-sidebar {
  position: fixed;
  top: 0;
  right: 0;
  bottom: 0;
  width: 360px;
  max-width: 90vw;
  background: var(--bg);
  border-left: 1px solid var(--border);
  overflow-y: auto;
  animation: slide-in 0.2s ease;
}

@keyframes slide-in {
  from { transform: translateX(100%); }
  to { transform: translateX(0); }
}

.vocab-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 1rem 1.5rem;
  border-bottom: 1px solid var(--border);
  position: sticky;
  top: 0;
  background: var(--bg);
}

.vocab-section {
  padding: 1rem 1.5rem;
}

.vocab-section h3 {
  font-size: 0.85rem;
  text-transform: uppercase;
  letter-spacing: 0.05em;
  color: var(--text-muted);
  margin-bottom: 0.75rem;
}

.vocab-search {
  margin-bottom: 0.75rem;
}

.word-card {
  padding: 0.6rem 0;
  border-bottom: 1px solid var(--border);
}

.word-main {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
}

.word-target {
  font-size: 1.1rem;
  font-weight: 500;
}

.word-translation {
  color: var(--text-muted);
  font-size: 0.9rem;
}

.word-context {
  font-size: 0.8rem;
  color: var(--text-muted);
  font-style: italic;
  margin-top: 0.2rem;
}

.srs-badge {
  display: inline-block;
  font-size: 0.7rem;
  padding: 0.1rem 0.4rem;
  border-radius: 3px;
  text-transform: uppercase;
  letter-spacing: 0.03em;
}

.srs-badge.new { background: var(--accent); color: white; }
.srs-badge.learning { background: var(--accent-soft); color: white; }
.srs-badge.mature { background: var(--success); color: var(--bg); }
```

**Step 3: Wire into app.cljs**

Add `[tutor.views.vocab :as vocab]` to requires and `[vocab/vocab-panel]` inside the `:ready` branch.

**Step 4: Verify in browser**

Expected: Click "Vocab" → sidebar slides in from right. Shows current session words and all words with search.

**Step 5: Commit**

```bash
git add src/main/tutor/views/vocab.cljs src/main/tutor/views/app.cljs resources/public/css/style.css
git commit -m "feat: vocabulary sidebar with search and SRS status badges"
```

---

### Task 15: Profile Selector in Top Bar

**Files:**
- Create: `src/main/tutor/views/profile_selector.cljs`
- Modify: `src/main/tutor/views/app.cljs`

**Step 1: Create profile_selector.cljs**

```clojure
(ns tutor.views.profile-selector
  (:require [re-frame.core :as rf]))

(defn profile-selector []
  (let [profiles @(rf/subscribe [:profiles])
        active-id @(rf/subscribe [:active-profile-id])]
    [:select.profile-select
     {:value (or active-id "")
      :on-change #(rf/dispatch [:profile/switch (.. % -target -value)])}
     (for [[id p] profiles]
       ^{:key id}
       [:option {:value id} (:name p)])]))
```

**Step 2: Wire into app.cljs top-bar**

Replace the `[:span (:name profile)]` in `top-bar` with `[profile-selector/profile-selector]`.

**Step 3: Add CSS**

```css
.profile-select {
  background: var(--bg-elevated);
  color: var(--text);
  border: 1px solid var(--border);
  border-radius: var(--radius);
  padding: 0.3rem 0.5rem;
  font-size: 0.9rem;
}
```

**Step 4: Commit**

```bash
git add src/main/tutor/views/profile_selector.cljs src/main/tutor/views/app.cljs resources/public/css/style.css
git commit -m "feat: profile selector dropdown in top bar"
```

---

### Task 16: Integration Test — Full Flow Verification

**Step 1: Manual integration test**

Start the dev server: `npx shadow-cljs watch app`

Test the following flow:
1. Clear localStorage, refresh → setup wizard appears
2. Enter API key, continue → profile form appears
3. Fill in language + name, click "Start Learning" → main app appears
4. Click "Settings" → modal opens, shows profile, can edit fields
5. Click "Start Conversation" → should attempt WebRTC connection (will fail without valid API key, but should show "Connecting..." then error state)
6. Enter a real API key → "Start Conversation" → should connect and allow voice conversation
7. Verify blackboard updates when model calls board tools
8. Verify vocab sidebar shows words when model calls record_vocabulary
9. End conversation → verify state resets cleanly

**Step 2: Fix any issues found during integration testing**

**Step 3: Commit any fixes**

```bash
git add -A
git commit -m "fix: integration test fixes"
```

---

## Execution Notes

- Tasks 1-5 are foundational and must be sequential
- Tasks 6-7 (persistence) can be done in parallel
- Tasks 8-10 must follow persistence
- Tasks 11-15 (UI components) can be parallelized after task 10
- Task 16 is the final integration check

The `:vocab/load-for-profile` event in task 7 needs the `:initialize` event from task 6 to load vocab on startup. Make sure `:initialize` dispatches `:vocab/load-for-profile` for the active profile after loading from localStorage.
