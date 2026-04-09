(ns tutor.views.setup
  (:require [reagent.core :as r]
            [re-frame.core :as rf]))

(defn api-key-step [on-next]
  (let [openai-key (r/atom "")
        google-key (r/atom "")]
    (fn []
      [:div.setup-step
       [:h2 "Welcome to Tutor"]
       [:p.setup-desc "Enter at least one API key to get started. "
        "Your keys are stored locally in this browser."]
       [:div.field
        [:label.label "OpenAI API Key"]
        [:input {:type "password"
                 :placeholder "sk-..."
                 :value @openai-key
                 :on-change #(reset! openai-key (.. % -target -value))}]]
       [:div.field
        [:label.label "Google API Key"]
        [:input {:type "password"
                 :placeholder "AIza..."
                 :value @google-key
                 :on-change #(reset! google-key (.. % -target -value))}]]
       [:button.primary {:on-click #(do
                                      (when (seq @openai-key)
                                        (rf/dispatch [:setup/save-api-key :openai @openai-key]))
                                      (when (seq @google-key)
                                        (rf/dispatch [:setup/save-api-key :google @google-key]))
                                      (on-next))
                         :disabled (and (empty? @openai-key) (empty? @google-key))}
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
