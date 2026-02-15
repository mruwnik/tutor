# Language Tutor — Design Document

Voice-first language learning web app powered by OpenAI's Realtime API.

## Architecture

Client-only single-page application. No backend server.

- **ClojureScript + re-frame** for UI and state management
- **shadow-cljs** for build tooling
- **WebRTC** direct to OpenAI Realtime API
- **localStorage** for settings and profiles
- **IndexedDB** for vocabulary persistence

The user provides their own OpenAI API key. The app mints ephemeral tokens
(via `/v1/realtime/client_secrets`) and uses those for the WebRTC SDP exchange
against `/v1/realtime/calls`. The real API key never touches the WebRTC layer.

## Data Model

### Global State

```clojure
{:api-key "sk-..."           ; fallback API key for all profiles
 :active-profile-id <uuid>}  ; currently selected profile
```

Stored in localStorage.

### Profile

```clojure
{:id <uuid>
 :name "Japanese Conversation"
 :api-key nil                 ; optional override, falls back to global
 :voice "marin"              ; alloy|ash|ballad|coral|echo|sage|shimmer|verse|marin|cedar
 :language "Japanese"
 :system-prompt "..."        ; user-editable custom instructions
 :mcp-servers []             ; list of remote MCP server URLs
 :user-level nil             ; assessed by model, persisted
 :created-at <timestamp>}
```

Stored in localStorage. Effective API key: `(or (:api-key profile) (:api-key global))`.

### Vocabulary Item

```clojure
{:id <uuid>
 :profile-id <uuid>
 :word "食べる"
 :translation "to eat"
 :context "The sentence it appeared in"
 :language "Japanese"
 :first-seen <timestamp>
 :last-reviewed <timestamp>
 :next-review <timestamp>
 :interval 1                 ; days until next review (SM-2)
 :ease-factor 2.5            ; SM-2 ease factor
 :repetitions 0}
```

Stored in IndexedDB, keyed by profile.

### Ephemeral State (app-db only, not persisted)

```clojure
{:session {:status :disconnected  ; :connecting | :connected | :disconnected | :error
           :pc nil                ; RTCPeerConnection
           :dc nil                ; DataChannel
           :error nil}

 :conversation {:items []         ; [{:id :role :transcript :timestamp}]
                :is-speaking false
                :is-responding false}

 :board {:sections []}            ; ordered list of board sections

 :vocab-current-session []}       ; words recorded this session
```

## WebRTC Connection Flow

```
User clicks "Start Conversation"
  1. Dispatch ::connect
  2. POST to /v1/realtime/client_secrets with real API key → ephemeral token
  3. Create RTCPeerConnection
  4. getUserMedia({audio: true}) → addTrack(mic)
  5. Create <audio> element, pc.ontrack → pipe model audio to it
  6. createDataChannel("oai-events")
  7. createOffer → setLocalDescription
  8. POST offer.sdp to /v1/realtime/calls with ephemeral token → answer SDP
  9. setRemoteDescription(answer)
  10. On data channel open → send session.update with profile config
  11. Dispatch ::connected
```

## re-frame Effect Handlers

| Effect key       | Action                                              |
|------------------|-----------------------------------------------------|
| `::rtc/connect`  | Full connection setup, stores pc/dc in app-db       |
| `::rtc/disconnect` | Closes peer connection, cleans up                 |
| `::rtc/send`     | Sends JSON event over data channel                  |

## Server Event → re-frame Dispatch Mapping

| Server event                               | re-frame event       | UI effect                    |
|--------------------------------------------|----------------------|------------------------------|
| `session.created` / `session.updated`      | `::session-ready`    | Connection confirmed         |
| `input_audio_buffer.speech_started`        | `::user-speaking`    | Show speaking indicator      |
| `input_audio_buffer.speech_stopped`        | `::user-stopped`     | Hide speaking indicator      |
| `response.output_audio_transcript.delta`   | `::transcript-delta` | Append to assistant transcript |
| `response.done`                            | `::response-done`    | Finalize transcript          |
| `response.function_call_arguments.done`    | `::function-call`    | Handle tool call             |
| `error`                                    | `::session-error`    | Show error state             |

Audio is handled entirely by WebRTC — no manual buffer management.
VAD is enabled by default (semantic_vad).

## Built-in Tools

Registered as function tools in the Realtime API session config.

### board_write

Add a block of markdown content to the blackboard.

```json
{"type": "function",
 "name": "board_write",
 "description": "Write content to the blackboard visible to the student. Supports markdown.",
 "parameters": {
   "type": "object",
   "properties": {
     "content": {"type": "string", "description": "Markdown content to display"},
     "section": {"type": "string", "description": "Optional named section to append to"}
   },
   "required": ["content"]}}
```

### board_section

Create or replace a named section on the blackboard.

```json
{"type": "function",
 "name": "board_section",
 "description": "Create or replace a named section on the blackboard.",
 "parameters": {
   "type": "object",
   "properties": {
     "name": {"type": "string", "description": "Section name"},
     "content": {"type": "string", "description": "Markdown content for this section"}
   },
   "required": ["name", "content"]}}
```

### board_clear

Clear the blackboard or a specific section.

```json
{"type": "function",
 "name": "board_clear",
 "description": "Clear the entire blackboard or a specific section.",
 "parameters": {
   "type": "object",
   "properties": {
     "section": {"type": "string", "description": "Section to clear. Omit to clear everything."}
   }}}
```

### record_vocabulary

Record a word to persistent vocabulary and display it on the board.

```json
{"type": "function",
 "name": "record_vocabulary",
 "description": "Record a new word the student learned or asked about. Saves for spaced repetition and shows on the blackboard.",
 "parameters": {
   "type": "object",
   "properties": {
     "word": {"type": "string", "description": "Word/phrase in target language"},
     "translation": {"type": "string", "description": "Translation in student's native language"},
     "context": {"type": "string", "description": "Example sentence or context"}
   },
   "required": ["word", "translation"]}}
```

### mark_reviewed

Update SRS state when a student successfully uses a review word.

```json
{"type": "function",
 "name": "mark_reviewed",
 "description": "Mark a vocabulary word as successfully reviewed. Call when the student correctly uses a word that was due for review.",
 "parameters": {
   "type": "object",
   "properties": {
     "word": {"type": "string", "description": "The word that was reviewed"},
     "quality": {"type": "integer", "description": "Review quality 0-5. 5=perfect recall, 3=correct with effort, 0=no recall",
                 "minimum": 0, "maximum": 5}
   },
   "required": ["word", "quality"]}}
```

### set_user_level

Persist the assessed language level to the profile.

```json
{"type": "function",
 "name": "set_user_level",
 "description": "Set the student's assessed language proficiency level. Call after evaluating through conversation.",
 "parameters": {
   "type": "object",
   "properties": {
     "level": {"type": "string", "description": "Proficiency level (e.g., A1, A2, B1, B2, C1, C2, or a free-form description)"},
     "notes": {"type": "string", "description": "Brief notes on strengths/weaknesses"}
   },
   "required": ["level"]}}
```

## MCP Integration

MCP servers are passed directly to the Realtime API session configuration:

```clojure
{:type "session.update"
 :session {:mcp_servers [{:url "https://example.com/mcp"}]
           ...}}
```

The Realtime API discovers tools from MCP servers automatically. Users configure
MCP server URLs per profile in settings. These work alongside the built-in tools.

## System Prompt Assembly

Built fresh on each connect as a pure function of `(profile, due-words) → string`.

```
1. Base tutoring prompt
   "You are a language tutor helping a student learn {language}.
    Converse naturally, correct mistakes gently, teach new concepts as
    they arise. You have a blackboard visible to the student — use it
    actively to write words, grammar notes, conjugation tables, and
    examples."

2. Level context
   "Student's assessed level: {level}"
   OR "Student's level is unknown. Assess through conversation and
       call set_user_level once you have a sense of their ability."

3. Profile custom prompt (user-editable)
   "{e.g., 'Focus on business vocabulary and formal register.'}"

4. Due vocabulary for review
   "These words are due for spaced repetition review. Weave them into
    conversation naturally — don't drill them:
    - 食べる (to eat) — last seen in 'お寿司を食べましたか？'
    - 飲む (to drink) — last seen in '何を飲みたいですか？'"

5. Tool usage instructions
   "Use board_write/board_section to show content on the blackboard.
    Use record_vocabulary when introducing words worth remembering.
    Use mark_reviewed when the student successfully uses a review word.
    Use set_user_level after assessing the student's proficiency."
```

## SM-2 Spaced Repetition Algorithm

```
on review(quality):  ; quality is 0-5
  if quality >= 3:   ; correct response
    repetitions += 1
    if repetitions == 1: interval = 1
    elif repetitions == 2: interval = 6
    else: interval = round(interval * ease-factor)
    ease-factor = max(1.3, ease-factor + (0.1 - (5 - quality) * (0.08 + (5 - quality) * 0.02)))
  else:              ; incorrect response
    repetitions = 0
    interval = 1
  next-review = now + interval days
```

## UI Layout

Voice-first. The UI stays out of the way during conversation.

```
┌──────────────────────────────────────────────────────────┐
│  [Profile ▾]  [Settings]                      [Vocab]    │
├────────────────────────────┬─────────────────────────────┤
│                            │                             │
│     ◉ ambient pulse        │   Blackboard                │
│   "Listening..."           │   ┌───────────────────────┐ │
│                            │   │ (model writes here    │ │
│   [ recent transcript      │   │  via tool calls —     │ │
│     fades in/out,          │   │  markdown rendered)   │ │
│     2-3 lines ]            │   │                       │ │
│                            │   └───────────────────────┘ │
├────────────────────────────┴─────────────────────────────┤
│              [ Start Conversation ]  /  [ End ]          │
└──────────────────────────────────────────────────────────┘
```

### Voice State Indicator (left panel center)

- **Disconnected:** "Start Conversation" button, profile name
- **Connecting:** spinner
- **Connected idle:** subtle ambient pulse, "Listening..."
- **User speaking:** pulse intensifies, "You're speaking..."
- **Model responding:** different color/pulse, live transcript streaming

### Blackboard (right panel)

Markdown-rendered surface. Model writes to it via board_write, board_section,
board_clear tool calls. Organized into named sections. Ephemeral per session.

### Transcript

Not a full chat log. Last 2-3 exchanges shown translucently, older ones
fade out. Expandable for full history.

### Vocab Panel

Accessed via top-right button. Slides over or opens as panel. Shows:
- Current session words (top)
- All vocabulary for profile (searchable, sortable)
- SRS status per word (new / learning / mature)
- Next review date

### Settings (modal)

- Global API key
- Profile CRUD (create, edit, delete, switch)
- Per-profile: name, language, voice dropdown, system prompt textarea,
  MCP server URLs list, optional API key override
- Audio input device selector (nice-to-have)

### First-Time Setup

1. "Welcome. Enter your OpenAI API key."
2. "What are you learning?" — language + profile name
3. Optional custom instructions
4. Creates profile, connects immediately

### Responsive Behavior

- Wide screens: two-column (voice state + blackboard)
- Narrow screens: blackboard as slide-up panel or tab toggle
