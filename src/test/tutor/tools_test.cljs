(ns tutor.tools-test
  (:require [cljs.test :refer-macros [deftest is testing]]
            [tutor.util.tools :as tools]))

(deftest test-tool-definitions-are-valid
  (testing "All tool definitions have required fields"
    (doseq [tool (tools/all-tool-definitions)]
      (is (= "function" (:type tool)) (str (:name tool) " missing type"))
      (is (string? (:name tool)) "missing name")
      (is (string? (:description tool)) (str (:name tool) " missing description"))
      (is (map? (:parameters tool)) (str (:name tool) " missing parameters")))))

(deftest test-tool-count
  (testing "Has all 6 built-in tools"
    (is (= 6 (count (tools/all-tool-definitions))))))

(deftest test-parse-function-call
  (testing "Parses function call from response output item"
    (let [item {:type "function_call"
                :name "record_vocabulary"
                :call_id "call_123"
                :arguments "{\"word\":\"食べる\",\"translation\":\"to eat\"}"}
          parsed (tools/parse-function-call item)]
      (is (= "record_vocabulary" (:name parsed)))
      (is (= "call_123" (:call-id parsed)))
      (is (= "食べる" (get-in parsed [:args :word]))))))
