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
