(ns tutor.smoke-test
  (:require [cljs.test :refer-macros [deftest is testing]]))

(deftest smoke-test
  (testing "Test runner works"
    (is (= 1 1))))
