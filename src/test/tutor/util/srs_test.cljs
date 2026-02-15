(ns tutor.util.srs-test
  (:require [cljs.test :refer-macros [deftest is testing]]
            [tutor.util.srs :as srs]))

;; --- review function ---

(deftest test-review-correct-first-time
  (testing "First correct review sets interval to 1 day, increments repetitions"
    (let [item {:interval 0 :ease-factor 2.5 :repetitions 0}
          result (srs/review item 4)]
      (is (= 1 (:repetitions result)))
      (is (= 1 (:interval result)))
      (is (> (:ease-factor result) 2.0)))))

(deftest test-review-correct-second-time
  (testing "Second correct review sets interval to 6 days"
    (let [item {:interval 1 :ease-factor 2.5 :repetitions 1}
          result (srs/review item 4)]
      (is (= 2 (:repetitions result)))
      (is (= 6 (:interval result))))))

(deftest test-review-correct-third-time
  (testing "Third correct review multiplies interval by ease factor"
    (let [item {:interval 6 :ease-factor 2.5 :repetitions 2}
          result (srs/review item 4)]
      (is (= 3 (:repetitions result)))
      (is (= 15 (:interval result))))))

(deftest test-review-correct-fourth-time
  (testing "Fourth correct review continues multiplying interval by ease factor"
    (let [item {:interval 15 :ease-factor 2.5 :repetitions 3}
          result (srs/review item 4)]
      (is (= 4 (:repetitions result)))
      (is (= 38 (:interval result))))))

(deftest test-review-incorrect-resets
  (testing "Incorrect review (quality < 3) resets repetitions and interval"
    (let [item {:interval 15 :ease-factor 2.5 :repetitions 3}
          result (srs/review item 2)]
      (is (= 0 (:repetitions result)))
      (is (= 1 (:interval result))))))

(deftest test-review-incorrect-preserves-ease
  (testing "Incorrect review does not change ease factor"
    (let [item {:interval 15 :ease-factor 2.5 :repetitions 3}
          result (srs/review item 1)]
      (is (= 2.5 (:ease-factor result))))))

(deftest test-review-quality-zero-resets
  (testing "Quality 0 (no recall) also resets"
    (let [item {:interval 6 :ease-factor 2.5 :repetitions 2}
          result (srs/review item 0)]
      (is (= 0 (:repetitions result)))
      (is (= 1 (:interval result))))))

(deftest test-ease-factor-minimum
  (testing "Ease factor never drops below 1.3"
    (let [item {:interval 1 :ease-factor 1.3 :repetitions 1}
          result (srs/review item 3)]
      (is (>= (:ease-factor result) 1.3)))))

(deftest test-ease-factor-decreases-on-low-quality
  (testing "Quality 3 (bare pass) decreases ease factor"
    (let [item {:interval 1 :ease-factor 2.5 :repetitions 1}
          result (srs/review item 3)]
      (is (< (:ease-factor result) 2.5)))))

(deftest test-review-perfect-quality
  (testing "Perfect quality (5) increases ease factor"
    (let [item {:interval 1 :ease-factor 2.5 :repetitions 1}
          result (srs/review item 5)]
      (is (> (:ease-factor result) 2.5)))))

(deftest test-review-quality-4-ease
  (testing "Quality 4 keeps ease factor roughly stable"
    (let [item {:interval 1 :ease-factor 2.5 :repetitions 1}
          result (srs/review item 4)]
      ;; SM-2 formula: ef + (0.1 - (5-q)*(0.08 + (5-q)*0.02))
      ;; q=4: 2.5 + 0.1 - 1*(0.08 + 1*0.02) = 2.5 + 0.1 - 0.1 = 2.5
      (is (== 2.5 (:ease-factor result))))))

(deftest test-next-review-date
  (testing "next-review is set to now + interval days"
    (let [now (js/Date. 2026 1 15)  ; Feb 15, 2026
          item {:interval 0 :ease-factor 2.5 :repetitions 0}
          result (srs/review item 4 now)]
      (is (some? result) "review should return a map")
      (is (some? (:next-review result)))
      (is (some? (:last-reviewed result)))
      ;; interval=1 for first correct, so next review should be ~1 day later
      (when (and (:next-review result) (some? result))
        (let [diff-ms (- (.getTime (:next-review result)) (.getTime now))
              diff-days (/ diff-ms (* 24 60 60 1000))]
          (is (== 1 diff-days)))))))

(deftest test-next-review-date-longer-interval
  (testing "next-review advances by the computed interval"
    (let [now (js/Date. 2026 1 15)
          item {:interval 1 :ease-factor 2.5 :repetitions 1}
          result (srs/review item 4 now)]
      (is (some? result) "review should return a map")
      (is (some? (:next-review result)))
      ;; Second correct review: interval=6
      (when (:next-review result)
        (let [diff-ms (- (.getTime (:next-review result)) (.getTime now))
              diff-days (/ diff-ms (* 24 60 60 1000))]
          (is (== 6 diff-days)))))))

(deftest test-last-reviewed-is-set
  (testing "last-reviewed is set to the provided timestamp"
    (let [now (js/Date. 2026 1 15)
          item {:interval 0 :ease-factor 2.5 :repetitions 0}
          result (srs/review item 4 now)]
      (is (some? result) "review should return a map")
      (is (some? (:last-reviewed result)))
      (when (:last-reviewed result)
        (is (= (.getTime now) (.getTime (:last-reviewed result))))))))

;; --- make-vocab-item ---

(deftest test-make-vocab-item
  (testing "Creates a new vocab item with SRS defaults"
    (let [item (srs/make-vocab-item {:word "食べる"
                                     :translation "to eat"
                                     :context "test context"
                                     :language "Japanese"
                                     :profile-id "abc"})]
      (is (= "食べる" (:word item)))
      (is (= "to eat" (:translation item)))
      (is (= "test context" (:context item)))
      (is (= "Japanese" (:language item)))
      (is (= "abc" (:profile-id item)))
      (is (= 0 (:repetitions item)))
      (is (= 2.5 (:ease-factor item)))
      (is (= 0 (:interval item)))
      (is (some? (:id item)))
      (is (some? (:first-seen item))))))

(deftest test-make-vocab-item-unique-ids
  (testing "Each call generates a unique id"
    (let [a (srs/make-vocab-item {:word "a" :translation "a" :language "en" :profile-id "x"})
          b (srs/make-vocab-item {:word "b" :translation "b" :language "en" :profile-id "x"})]
      (is (not= (:id a) (:id b))))))

(deftest test-make-vocab-item-empty-context
  (testing "Missing context defaults to empty string"
    (let [item (srs/make-vocab-item {:word "x" :translation "y" :language "en" :profile-id "p"})]
      (is (= "" (:context item))))))

;; --- due-words ---

(deftest test-due-words
  (testing "Filters words that are due for review (next-review <= now)"
    (let [now    (js/Date. 2026 1 15)
          past   (js/Date. 2026 1 10)
          future (js/Date. 2026 1 20)
          words [{:word "a" :next-review past}
                 {:word "b" :next-review future}
                 {:word "c" :next-review now}]]
      (is (= 2 (count (srs/due-words words now)))))))

(deftest test-due-words-all-past
  (testing "All words due when all in the past"
    (let [now   (js/Date. 2026 1 15)
          words [{:word "a" :next-review (js/Date. 2026 0 1)}
                 {:word "b" :next-review (js/Date. 2026 0 15)}]]
      (is (= 2 (count (srs/due-words words now)))))))

(deftest test-due-words-none-due
  (testing "No words due when all in the future"
    (let [now   (js/Date. 2026 1 15)
          words [{:word "a" :next-review (js/Date. 2026 5 1)}
                 {:word "b" :next-review (js/Date. 2026 11 1)}]]
      (is (= 0 (count (srs/due-words words now)))))))

(deftest test-due-words-empty-list
  (testing "Empty input returns empty"
    (let [now (js/Date. 2026 1 15)]
      (is (= 0 (count (srs/due-words [] now)))))))
