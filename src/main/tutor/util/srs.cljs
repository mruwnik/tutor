(ns tutor.util.srs)

(defn- compute-ease-factor [ease quality]
  (max 1.3
       (+ ease (- 0.1 (* (- 5 quality) (+ 0.08 (* (- 5 quality) 0.02)))))))

(defn- days->ms [days]
  (* days 24 60 60 1000))

(defn review
  ([item quality]
   (review item quality (js/Date.)))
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
         next-review (js/Date. (+ (.getTime now) (days->ms interval)))]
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
  ([words]
   (due-words words (js/Date.)))
  ([words now]
   (filter #(<= (.getTime (:next-review %)) (.getTime now)) words)))
