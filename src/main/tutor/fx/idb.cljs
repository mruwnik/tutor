(ns tutor.fx.idb
  (:require [re-frame.core :as rf]
            ["idb" :as idb]))

(def db-name "tutor-vocab")
(def db-version 3)
(def store-name "vocabulary")
(def summary-store "summaries")

(defn open-db []
  (.openDB idb db-name db-version
           #js {:upgrade (fn [db old-version _new-version tx]
                           ;; v3: recreate stores with valid key paths (underscores, not hyphens)
                           (when (< old-version 3)
                             ;; Drop old stores if they exist
                             (when (.contains (.-objectStoreNames db) store-name)
                               (.deleteObjectStore db store-name))
                             (when (.contains (.-objectStoreNames db) summary-store)
                               (.deleteObjectStore db summary-store))
                             ;; Recreate with underscore key paths
                             (let [store (.createObjectStore db store-name #js {:keyPath "id"})]
                               (.createIndex store "profile_id" "profile_id" #js {:unique false})
                               (.createIndex store "word" "word" #js {:unique false}))
                             (let [store (.createObjectStore db summary-store #js {:keyPath "id"})]
                               (.createIndex store "profile_id" "profile_id" #js {:unique false}))))}))

(defn- clj->idb [item]
  (let [obj (clj->js (-> item
                         (update :first-seen #(when % (.getTime %)))
                         (update :last-reviewed #(when % (.getTime %)))
                         (update :next-review #(when % (.getTime %)))))]
    ;; IDB key paths require valid JS identifiers — use underscore
    (when-let [v (aget obj "profile-id")]
      (aset obj "profile_id" v)
      (js-delete obj "profile-id"))
    obj))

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
                      idx (.index (.-store tx) "profile_id")]
                  (.getAll idx profile-id))))
       (.then (fn [results]
                (let [items (mapv idb->clj (array-seq results))]
                  (rf/dispatch (conj on-success items))))))))

(rf/reg-fx
 :idb/put-summary
 (fn [{:keys [summary]}]
   (-> (open-db)
       (.then (fn [db]
                (let [obj (clj->js summary)]
                  ;; Use underscore key path for IDB compatibility
                  (when-let [v (aget obj "profile-id")]
                    (aset obj "profile_id" v)
                    (js-delete obj "profile-id"))
                  (.put (.transaction db summary-store "readwrite")
                        summary-store obj)))))))

(rf/reg-fx
 :idb/load-profile-summaries
 (fn [{:keys [profile-id on-success]}]
   (-> (open-db)
       (.then (fn [db]
                (let [tx (.transaction db summary-store "readonly")
                      idx (.index (.-store tx) "profile_id")]
                  (.getAll idx profile-id))))
       (.then (fn [results]
                (let [items (->> (array-seq results)
                                 (mapv #(js->clj % :keywordize-keys true))
                                 (sort-by :timestamp))]
                  (rf/dispatch (conj on-success items))))))))
