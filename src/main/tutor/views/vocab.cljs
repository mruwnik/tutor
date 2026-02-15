(ns tutor.views.vocab
  (:require [clojure.string :as str]
            [re-frame.core :as rf]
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
        all-words @(rf/subscribe [:vocab-for-profile])
        search (r/atom "")]
    (when show
      (fn []
        (let [filtered (if (seq @search)
                         (filter #(or (str/includes? (:word %) @search)
                                      (str/includes? (:translation %) @search))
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
