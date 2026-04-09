(ns tutor.events
  (:require [clojure.string :as str]
            [re-frame.core :as rf]
            [tutor.db :as db]
            [tutor.fx.storage]
            [tutor.fx.idb]
            [tutor.util.provider :as provider]
            [tutor.util.srs :as srs]
            [tutor.util.prompt :as prompt]
            [tutor.util.tools :as tools]))

;; -- Initialize --

(rf/reg-event-fx
 :initialize
 [(rf/inject-cofx :storage/load)]
 (fn [{:keys [stored-state]} _]
   (let [db (if stored-state
              (-> db/default-db
                  (assoc :global (or (:global stored-state) (:global db/default-db)))
                  (assoc :profiles (or (:profiles stored-state) {})))
              db/default-db)
         active-id (get-in db [:global :active-profile-id])]
     (cond-> {:db db}
       active-id (assoc :dispatch [:vocab/load-for-profile active-id])))))

;; -- Persistence --

(rf/reg-event-fx
 :persist!
 (fn [{:keys [db]} _]
   {:storage/save {:global (:global db)
                   :profiles (:profiles db)}}))

;; -- UI --

(rf/reg-event-db
 :set-ui
 (fn [db [_ key value]]
   (assoc-in db [:ui key] value)))

;; -- Vocab --

(rf/reg-event-fx
 :vocab/load-for-profile
 (fn [_ [_ profile-id]]
   {:idb/load-profile-vocab {:profile-id profile-id
                             :on-success [:vocab/loaded profile-id]}
    :idb/load-profile-summaries {:profile-id profile-id
                                 :on-success [:summary/loaded profile-id]}}))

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

;; -- Profile Management --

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
                      (ffirst profiles))]
     {:db (-> db
              (assoc :profiles profiles)
              (cond-> new-active (assoc-in [:global :active-profile-id] new-active)))
      :dispatch [:persist!]})))

(rf/reg-event-fx
 :profile/switch
 (fn [{:keys [db]} [_ profile-id]]
   {:db (-> db
            (assoc-in [:global :active-profile-id] profile-id)
            (assoc :conversation {:items [] :is-speaking false :is-responding false})
            (assoc-in [:board :sections] []))
    :dispatch-n [[:persist!]
                 [:disconnect]
                 [:vocab/load-for-profile profile-id]]}))

(rf/reg-event-fx
 :global/update
 (fn [{:keys [db]} [_ k v]]
   {:db (assoc-in db [:global k] v)
    :dispatch [:persist!]}))

(rf/reg-event-fx
 :global/update-api-key
 (fn [{:keys [db]} [_ provider key]]
   {:db (assoc-in db [:global (case provider
                                :openai :openai-api-key
                                :google :google-api-key)] key)
    :dispatch [:persist!]}))

;; -- Setup --

(rf/reg-event-fx
 :setup/save-api-key
 (fn [{:keys [db]} [_ provider api-key]]
   {:db (assoc-in db [:global (case provider
                                :openai :openai-api-key
                                :google :google-api-key)] api-key)
    :dispatch [:persist!]}))

(rf/reg-event-fx
 :setup/create-profile
 (fn [{:keys [db]} [_ {:keys [name topic language custom-prompt]}]]
   (let [id (str (random-uuid))
         profile {:id id
                  :name name
                  :openai-api-key nil
                  :google-api-key nil
                  :voice nil
                  :topic (or topic language "")
                  :speed "normal"
                  :system-prompt (or custom-prompt "")
                  :mcp-servers []
                  :disabled-tools #{}
                  :user-level nil
                  :created-at (.toISOString (js/Date.))}]
     {:db (-> db
              (assoc-in [:profiles id] profile)
              (assoc-in [:global :active-profile-id] id))
      :dispatch [:persist!]})))

;; -- WebRTC Connection --

(rf/reg-event-fx
 :connect
 (fn [{:keys [db]} _]
   (let [profile (get-in db [:profiles (get-in db [:global :active-profile-id])])
         model (or (:model profile) (get-in db [:global :model]) "gpt-realtime")
         prov (provider/model->provider model)
         api-key (case prov
                   :openai (or (:openai-api-key profile) (get-in db [:global :openai-api-key]))
                   :gemini (or (:google-api-key profile) (get-in db [:global :google-api-key])))
         voice (or (:voice profile) (get-in db [:global :voice]))
         voice (if (some #{voice} (provider/voices-for-model model))
                 voice
                 (provider/default-voice-for-model model))
         due (srs/due-words (get-in db [:vocab :by-profile (:id profile)] []))
         summaries (get-in db [:summaries :by-profile (:id profile)] [])
         instructions (prompt/build-system-prompt profile due summaries)
         disabled (or (:disabled-tools profile) #{})
         enabled-tools (vec (remove #(disabled (:name %)) (tools/all-tool-definitions)))
         session-config {:model model
                         :modalities ["audio" "text"]
                         :voice voice
                         :input_audio_transcription {:model "whisper-1"}
                         :turn_detection {:type "semantic_vad"}
                         :instructions instructions
                         :tools enabled-tools
                         :tool_choice "auto"}
         session-config (if (seq (:mcp-servers profile))
                          (assoc session-config
                                 :mcp_servers
                                 (mapv (fn [{:keys [url token]}]
                                         (cond-> {:url url}
                                           token (assoc :client_secret token)))
                                       (:mcp-servers profile)))
                          session-config)]
     {:db (assoc db :session {:status :connecting :provider prov :conn nil :error nil})
      :session/connect {:provider prov
                        :api-key api-key
                        :model model
                        :voice voice
                        :instructions instructions
                        :tools enabled-tools
                        :session-config session-config}})))

(rf/reg-event-db
 :session/connected
 (fn [db [_ provider conn]]
   (-> db
       (assoc :session {:status :connected :provider provider :conn conn :error nil})
       (assoc :conversation {:items [] :is-speaking false :is-responding false})
       (assoc-in [:board :sections] [])
       (assoc-in [:vocab :current-session] []))))

(rf/reg-event-db
 :session/error
 (fn [db [_ error-msg]]
   (-> db
       (assoc-in [:session :status] :error)
       (assoc-in [:session :error] error-msg))))

(rf/reg-event-fx
 :disconnect
 (fn [{:keys [db]} _]
   (let [items (get-in db [:conversation :items])
         has-conversation (> (count items) 1)
         provider (get-in db [:session :provider])
         conn (get-in db [:session :conn])]
     (cond-> {:db (assoc db :session {:status :disconnected :provider nil :conn nil :error nil})
              :session/disconnect {:provider provider :conn conn}}
       has-conversation (assoc :dispatch [:summary/generate])))))

(rf/reg-event-db
 :session/ready
 (fn [db _] db))

(rf/reg-event-db
 :speech-started
 (fn [db _]
   (assoc-in db [:conversation :is-speaking] true)))

(rf/reg-event-db
 :speech-stopped
 (fn [db _]
   (assoc-in db [:conversation :is-speaking] false)))

(rf/reg-event-db
 :response-started
 (fn [db _]
   (assoc-in db [:conversation :is-responding] true)))

(rf/reg-event-db
 :transcript-delta
 (fn [db [_ event]]
   (let [items (get-in db [:conversation :items])
         delta (:delta event)]
     (if (and (seq items) (= :assistant (:role (peek items))))
       (update-in db [:conversation :items (dec (count items)) :transcript] str delta)
       (update-in db [:conversation :items] conj
                  {:id (str (random-uuid))
                   :role :assistant
                   :transcript (or delta "")
                   :timestamp (js/Date.)})))))

(rf/reg-event-db
 :user-transcript
 (fn [db [_ event]]
   (let [transcript (:transcript event)]
     (when (seq transcript)
       (update-in db [:conversation :items] conj
                  {:id (str (random-uuid))
                   :role :user
                   :transcript transcript
                   :timestamp (js/Date.)})))))

(rf/reg-event-fx
 :response-done
 (fn [{:keys [db]} [_ event]]
   (let [db (assoc-in db [:conversation :is-responding] false)
         outputs (get-in event [:response :output] [])
         fn-calls (filter #(= "function_call" (:type %)) outputs)]
     (if (seq fn-calls)
       {:db db
        :dispatch-n (mapv (fn [fc] [:handle-tool-call (tools/parse-function-call fc)]) fn-calls)}
       {:db db}))))

;; -- Tool Call Handlers --

(defn send-tool-result [db call-id output]
  {:session/send {:provider (get-in db [:session :provider])
                  :conn (get-in db [:session :conn])
                  :event {:type :tool-result :call-id call-id :output output}}
   :dispatch-later [{:ms 50 :dispatch [:request-response]}]})

(rf/reg-event-fx
 :request-response
 (fn [{:keys [db]} _]
   {:session/send {:provider (get-in db [:session :provider])
                   :conn (get-in db [:session :conn])
                   :event {:type :response-create}}}))

(rf/reg-event-fx
 :handle-tool-call
 (fn [{:keys [db]} [_ {:keys [name call-id args]}]]
   (case name
     "board_write"        {:dispatch [:board/write args call-id]}
     "board_section"      {:dispatch [:board/section args call-id]}
     "board_clear"        {:dispatch [:board/clear args call-id]}
     "board_chart"        {:dispatch [:board/chart args call-id]}
     "record_vocabulary"  {:dispatch [:vocab/record args call-id]}
     "mark_reviewed"      {:dispatch [:vocab/mark-reviewed args call-id]}
     "set_user_level"     {:dispatch [:level/set args call-id]}
     {:session/send {:provider (get-in db [:session :provider])
                     :conn (get-in db [:session :conn])
                     :event {:type :tool-result :call-id call-id :output {}}}})))

;; -- Board Tools --

(rf/reg-event-fx
 :board/write
 (fn [{:keys [db]} [_ {:keys [content section]} call-id]]
   (let [sections (get-in db [:board :sections])
         db (if section
              (let [idx (some (fn [[i s]] (when (= section (:name s)) i))
                              (map-indexed vector sections))]
                (if idx
                  (update-in db [:board :sections idx :content] str "\n\n" content)
                  (update-in db [:board :sections] conj {:name section :content content})))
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

(rf/reg-event-fx
 :board/chart
 (fn [{:keys [db]} [_ args call-id]]
   (let [section-name (:section args)
         chart-data (dissoc args :section)
         entry {:name section-name :chart chart-data}
         sections (get-in db [:board :sections])
         db (if section-name
              (let [idx (some (fn [[i s]] (when (= section-name (:name s)) i))
                              (map-indexed vector sections))]
                (if idx
                  (assoc-in db [:board :sections idx] entry)
                  (update-in db [:board :sections] conj entry)))
              (update-in db [:board :sections] conj entry))]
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
                                    :language (:topic profile)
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
 (fn [{:keys [db]} [_ {:keys [level]} call-id]]
   (let [profile-id (get-in db [:global :active-profile-id])]
     (merge
      {:db (assoc-in db [:profiles profile-id :user-level] level)
       :dispatch [:persist!]}
      (send-tool-result db call-id {:status "ok" :level level})))))

;; -- Conversation Summaries --

(defn- transcript->text [items]
  (->> items
       (map (fn [{:keys [role transcript]}]
              (str (name role) ": " transcript)))
       (str/join "\n")))

(rf/reg-fx
 :summary/call-api
 (fn [{:keys [api-key transcript on-success]}]
   (-> (js/fetch "https://api.openai.com/v1/chat/completions"
                 #js {:method "POST"
                      :headers #js {"Authorization" (str "Bearer " api-key)
                                    "Content-Type" "application/json"}
                      :body (js/JSON.stringify
                             (clj->js
                              {:model "gpt-4o-mini"
                               :messages [{:role "system"
                                           :content "Summarize this tutoring conversation in 2-3 sentences. Focus on: what topics were covered, what the student learned or struggled with, and where to pick up next time. Be concise."}
                                          {:role "user"
                                           :content transcript}]
                               :max_tokens 200}))})
       (.then (fn [r] (.json r)))
       (.then (fn [^js data]
                (let [summary (.. data -choices (at 0) -message -content)]
                  (rf/dispatch (conj on-success summary)))))
       (.catch (fn [_])))))

(rf/reg-event-fx
 :summary/generate
 (fn [{:keys [db]} _]
   (let [items (get-in db [:conversation :items])
         profile-id (get-in db [:global :active-profile-id])
         api-key (or (get-in db [:profiles profile-id :openai-api-key])
                     (get-in db [:global :openai-api-key]))]
     (when (and (seq items) api-key)
       {:summary/call-api {:api-key api-key
                           :transcript (transcript->text items)
                           :on-success [:summary/store profile-id]}}))))

(rf/reg-event-fx
 :summary/store
 (fn [{:keys [db]} [_ profile-id text]]
   (let [summary {:id (str (random-uuid))
                  :profile-id profile-id
                  :text text
                  :timestamp (.getTime (js/Date.))}]
     {:db (update-in db [:summaries :by-profile profile-id]
                     (fnil conj []) summary)
      :idb/put-summary {:summary summary}})))

(rf/reg-event-db
 :summary/loaded
 (fn [db [_ profile-id summaries]]
   (assoc-in db [:summaries :by-profile profile-id] summaries)))
