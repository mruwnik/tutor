(ns tutor.views.setup
  (:require [reagent.core :as r]
            [re-frame.core :as rf]))

(defn api-key-step [on-next]
  (let [key-val (r/atom "")]
    (fn []
      [:div.setup-step
       [:h2 "Welcome to Tutor"]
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
  (let [form (r/atom {:name "" :topic "" :custom-prompt ""})]
    (fn []
      [:div.setup-step
       [:h2 "Create Your First Profile"]
       [:p.setup-desc "Each profile is a learning context — a topic, language, skill, or anything you want to learn."]
       [:div.field
        [:label.label "What do you want to learn?"]
        [:input {:type "text"
                 :placeholder "e.g., Japanese, guitar theory, organic chemistry..."
                 :value (:topic @form)
                 :on-change #(swap! form assoc :topic (.. % -target -value))}]]
       [:div.field
        [:label.label "Profile name"]
        [:input {:type "text"
                 :placeholder "e.g., Japanese Conversation, Music Theory"
                 :value (:name @form)
                 :on-change #(swap! form assoc :name (.. % -target -value))}]]
       [:div.field
        [:label.label "Any specific focus? (optional)"]
        [:textarea {:placeholder "e.g., Business vocabulary, jazz harmony, reaction mechanisms..."
                    :value (:custom-prompt @form)
                    :on-change #(swap! form assoc :custom-prompt (.. % -target -value))}]]
       [:button.primary {:on-click #(when (and (seq (:name @form)) (seq (:topic @form)))
                                      (rf/dispatch [:setup/create-profile @form]))
                         :disabled (or (empty? (:name @form)) (empty? (:topic @form)))}
        "Start Learning"]])))

(defn setup-wizard []
  (let [step (r/atom :api-key)]
    (fn []
      [:div.setup-container
       (case @step
         :api-key [api-key-step #(reset! step :profile)]
         :profile [profile-step])])))
