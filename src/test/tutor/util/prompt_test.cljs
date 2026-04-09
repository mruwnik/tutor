(ns tutor.util.prompt-test
  (:require [cljs.test :refer-macros [deftest is testing]]
            [tutor.util.prompt :as prompt]))

(deftest test-build-prompt-basic
  (testing "Builds prompt with language and unknown level"
    (let [profile {:topic "Japanese" :system-prompt "" :user-level nil}
          result (prompt/build-system-prompt profile [] [])]
      (is (string? result))
      (is (re-find #"Japanese" result))
      (is (re-find #"[Aa]ssess" result)))))

(deftest test-build-prompt-with-level
  (testing "Includes known level"
    (let [profile {:topic "Spanish" :system-prompt "" :user-level "B1"}
          result (prompt/build-system-prompt profile [] [])]
      (is (re-find #"B1" result))
      (is (nil? (re-find #"[Aa]ssess" result))))))

(deftest test-build-prompt-with-custom-instructions
  (testing "Includes user's custom prompt"
    (let [profile {:topic "French"
                   :system-prompt "Focus on cooking vocabulary"
                   :user-level "A2"}
          result (prompt/build-system-prompt profile [] [])]
      (is (re-find #"cooking vocabulary" result)))))

(deftest test-build-prompt-with-due-words
  (testing "Includes due vocabulary words"
    (let [profile {:topic "Japanese" :system-prompt "" :user-level "A1"}
          due [{:word "食べる" :translation "to eat" :context "お寿司を食べましたか"}
               {:word "飲む" :translation "to drink" :context ""}]
          result (prompt/build-system-prompt profile due [])]
      (is (re-find #"食べる" result))
      (is (re-find #"飲む" result))
      (is (re-find #"to eat" result)))))

(deftest test-build-prompt-empty-due-words
  (testing "No due words section when list is empty"
    (let [profile {:topic "Japanese" :system-prompt "" :user-level "A1"}
          result (prompt/build-system-prompt profile [] [])]
      (is (nil? (re-find #"due for.*review" result))))))
