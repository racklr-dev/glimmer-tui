(ns glimmer-tui.selection-test
  "The one selection region, reduced from nodecode's mouse suite: pointer
  gestures over the composed frame (press, double-click word, drag, release),
  the marked text a copy reads, and the spans an overlay wash paints.
  Headless: every function is a pure state transition over a selection map,
  so the app owns when to persist it and the loop owns when to fold it."
  (:require [clojure.test :refer [deftest is testing]]
            [glimmer-tui.selection :as sel]))

(def lines
  "A three-row frame, the shape screen/lines answers. Row lengths: 21, 20, 17."
  ["  the quick brown fox"
   "  jumps over the dog"
   "  lazy, then gone"])

(deftest press-anchors-and-arms-a-drag
  (let [s (sel/press nil 5 0 1000 lines)]
    (is (= [5 0] (:anchor s)))
    (is (= [5 0] (:active s)))
    (is (true? (:dragging? s)))))

(deftest press-on-another-cell-re-anchors
  (let [s (-> nil (sel/press 5 0 1000 lines) (sel/press 2 1 1100 lines))]
    (is (= [2 1] (:anchor s)))
    (is (= [2 1] (:active s)))))

(deftest drag-extends-the-mark-and-release-ends-it
  (let [s (-> nil
              (sel/press 5 0 1000 lines)
              (sel/drag-to 9 0)
              (sel/release))]
    (is (false? (:dragging? s)))
    (is (= [5 0] (:anchor s)))
    (is (= [9 0] (:active s)))
    (is (sel/selection? s))))

(deftest a-single-click-marks-nothing
  (let [s (-> nil (sel/press 5 0 1000 lines) (sel/release))]
    (is (not (sel/selection? s)))
    (is (nil? (sel/selected-text s lines)))))

(deftest double-click-selects-the-word-under-the-pointer
  (testing "same cell within 400ms: the word run around it, both ends in"
    (let [s (-> nil
                (sel/press 7 0 1000 lines)          ; inside "quick"
                (sel/press 7 0 1200 lines)          ; the double
                (sel/release))]
      (is (sel/selection? s))
      (is (= "quick" (sel/selected-text s lines)))
      (is (= [[0 6 10]] (sel/mark-spans s lines)))))
  (testing "a match consumes the pair: a triple click starts a fresh cycle"
    (let [s (-> nil
                (sel/press 7 0 1000 lines)
                (sel/press 7 0 1200 lines)          ; double: word marked
                (sel/press 7 0 1300 lines))]        ; third: back to a caret press
      (is (not (sel/selection? s)))
      (is (true? (:dragging? s)))))
  (testing "a press past the 400ms window is a fresh anchor, not a double"
    (let [s (-> nil (sel/press 7 0 1000 lines) (sel/press 7 0 1500 lines))]
      (is (not (sel/selection? s)))))
  (testing "a double-click on a separator marks nothing"
    (let [s (-> nil
                (sel/press 1 0 1000 lines)          ; a leading blank
                (sel/press 1 0 1200 lines))]
      (is (not (sel/selection? s))))))

(deftest word-span-at-walks-the-run
  (is (= [6 11] (sel/word-span-at "  the quick brown" 6)))   ; "quick", end exclusive
  (is (nil? (sel/word-span-at "  the quick" 1)))            ; a separator
  (is (nil? (sel/word-span-at "ab" 5)))                     ; past the end
  (is (= [0 2] (sel/word-span-at "ab" 0)))
  (testing "underscores and non-ascii stay in the word"
    (is (= [0 10] (sel/word-span-at "snake_case 123" 3)))   ; the underscore joins
    (is (= [0 4] (sel/word-span-at "café noir" 1)))         ; é is a word char, space breaks
    (is (= [11 14] (sel/word-span-at "snake_case 123" 12))))) ; the digits run

(deftest selected-text-reads-marked-rows
  (testing "one row: both ends in, as the screen shows"
    (let [s (-> nil (sel/press 2 0 1000 lines) (sel/drag-to 4 0) (sel/release))]
      (is (= "the" (sel/selected-text s lines)))))
  (testing "many rows: first to row end, middles whole, last to the active cell"
    (let [s (-> nil
                (sel/press 6 0 1000 lines)     ; inside "quick" on row 0
                (sel/drag-to 5 2)              ; inside "lazy" on row 2
                (sel/release))]
      (is (= "quick brown fox\n  jumps over the dog\n  lazy"
             (sel/selected-text s lines)))))
  (testing "an upward drag reads the same text: reading order normalizes"
    (let [s (-> nil
                (sel/press 5 2 1000 lines)
                (sel/drag-to 6 0)
                (sel/release))]
      (is (= "quick brown fox\n  jumps over the dog\n  lazy"
             (sel/selected-text s lines)))))
  (testing "a mark past a row's end clamps to it"
    (let [s (-> nil (sel/press 2 0 1000 lines) (sel/drag-to 99 0) (sel/release))]
      (is (= "the quick brown fox" (sel/selected-text s lines)))))
  (testing "right-trim keeps the copy free of padding the screen painted"
    (let [padded ["the quick brown fox       "
                  "  jumps over the dog"
                  "  lazy, then gone"]
          s (-> nil
                (sel/press 0 0 1000 padded)
                (sel/drag-to 24 2)             ; past the last row's end
                (sel/release))]
      (is (= "the quick brown fox\n  jumps over the dog\n  lazy, then gone"
             (sel/selected-text s padded))))))

(deftest mark-spans-cover-every-marked-row
  (testing "reading order, one span per row, both ends in"
    (let [s (-> nil
                (sel/press 6 0 1000 lines)
                (sel/drag-to 5 2)
                (sel/release))]
      (is (= [[0 6 20] [1 0 19] [2 0 5]] (sel/mark-spans s lines)))))
  (testing "no selection, no spans"
    (is (= [] (sel/mark-spans nil lines)))))
