(ns tutor.util.prompt
  (:require [clojure.string :as str]))

(defn- base-prompt [language]
  (str "You are a language tutor helping a student learn " language ". "
       "Converse naturally, correct mistakes gently, and teach new concepts "
       "as they arise. You have a blackboard visible to the student — use it "
       "actively to write words, grammar notes, conjugation tables, and examples."))

(defn- level-section [level]
  (if level
    (str "\n\nStudent's level: " level ".")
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
              (str/join "\n")))))

(def tool-instructions
  (str "\n\nTool usage:"
       "\n- Use board_write/board_section to show content on the blackboard."
       "\n- Use board_clear to clear the board or a section."
       "\n- Use record_vocabulary when introducing words worth remembering."
       "\n- Use mark_reviewed when the student successfully uses a review word."
       "\n- Use set_user_level after determining the student's proficiency."))

(defn build-system-prompt [profile due-words]
  (str (base-prompt (:language profile))
       (level-section (:user-level profile))
       (custom-section (:system-prompt profile))
       (vocab-section due-words)
       tool-instructions))
