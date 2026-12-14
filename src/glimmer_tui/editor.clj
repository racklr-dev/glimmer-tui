(ns glimmer-tui.editor
  "A multi-line text editor widget, ported from nodecode's editor.lisp core.

  The editing core is pure: a buffer is a vector of lines, a cursor is [row col],
  and every operation (insert, delete, kill-line, move) returns a new buffer +
  cursor. The widget wraps that in a reactive atom so typing is not clobbered by
  re-renders (widget.clj :sync-state already guards that). Kill-ring keeps the
  last killed text for yank."
  (:require [glimmer-tui.widget :as w]
            [glimmer-tui.screen :as scr]))

(defn lines-of
  "Split a string (or pass through a vector) into a vector of lines."
  [v]
  (if (string? v) (vec (clojure.string/split v #"\n")) (vec v)))

(defn text-of
  "Join lines back into a string."
  [lines]
  (clojure.string/join "\n" lines))

(defn insert!
  "Insert `s` at the cursor, returning [lines cursor]."
  [lines [r c] s]
  (let [line (nth lines r "")
        before (subs line 0 (min c (count line)))
        after (subs line (min c (count line)))
        new-line (str before s after)
        nl (assoc lines r new-line)]
    [nl [r (+ c (count s))]]))

(defn backspace!
  "Delete the char before the cursor, or join with the line above."
  [lines [r c]]
  (if (pos? c)
    (let [line (nth lines r)
          nl (assoc lines r (str (subs line 0 (dec c)) (subs line c)))]
      [nl [r (dec c)]])
    (if (pos? r)
      (let [prev (nth lines (dec r))
            cur (nth lines r)
            nl (-> lines
                   (assoc (dec r) (str prev cur))
                   (assoc r nil))
            nl (vec (keep identity nl))]
        [nl [(dec r) (count prev)]])
      [lines [0 0]])))

(defn kill-line!
  "Kill from cursor to end of line, pushing the killed text onto the ring."
  [lines [r c] ring]
  (let [line (nth lines r)
        killed (subs line c)]
    [(assoc lines r (subs line 0 c)) [r c] (conj ring killed)]))

(defn yank!
  "Insert the most recent ring entry at the cursor."
  [lines cursor ring]
  (when (seq ring)
    (let [s (peek ring)]
      (insert! lines cursor s))))

(defn move!
  "Move the cursor by [dr dc], clamped to the buffer."
  [lines [r c] [dr dc]]
  (let [nr (max 0 (min (dec (count lines)) (+ r dr)))
        line (nth lines nr)
        nc (max 0 (min (count line) (+ c dc)))]
    [lines [nr nc]]))

(def editor-spec
  {:container :none
   :measure (fn [props _] {:w 40 :h (count (:lines _))})
   :paint (fn [screen rect props _ _]
            (doseq [i (range (:h rect))]
              (when-let [line (nth (:lines props) i nil)]
                (scr/put! screen (:x rect) (+ (:y rect) i) line
                          {:fg -1 :bg -1}))))
   :init-state (fn [props] {:lines (lines-of (:value props ""))
                            :cursor [0 0]
                            :ring []})
   :key (fn [widget event]
          (let [{:keys [lines cursor ring]} @widget
                ev (:event event)]
            (cond
              (= ev :char) (do (swap! widget update :lines (fn [l] (first (insert! l cursor (:char event)))))
                               (swap! widget update :cursor (fn [_] (second (insert! lines cursor (:char event)))))
                               true)
              (= ev :backspace) (do (swap! widget (fn [s] (let [[l c] (backspace! (:lines s) (:cursor s))] (assoc s :lines l :cursor c)))) true)
              (= ev :kill-line) (do (swap! widget (fn [s] (let [[l c rg] (kill-line! (:lines s) (:cursor s) (:ring s))] (assoc s :lines l :cursor c :ring rg)))) true)
              (= ev :yank) (do (swap! widget (fn [s] (let [l (yank! (:lines s) (:cursor s) (:ring s))] (if l (assoc s :lines (first l) :cursor (second l)) s)))) true)
              (= ev :left) (do (swap! widget (fn [s] (let [[l c] (move! (:lines s) (:cursor s) [0 -1])] (assoc s :cursor c)))) true)
              (= ev :right) (do (swap! widget (fn [s] (let [[l c] (move! (:lines s) (:cursor s) [0 1])] (assoc s :cursor c)))) true)
              (= ev :up) (do (swap! widget (fn [s] (let [[l c] (move! (:lines s) (:cursor s) [-1 0])] (assoc s :cursor c)))) true)
              (= ev :down) (do (swap! widget (fn [s] (let [[l c] (move! (:lines s) (:cursor s) [1 0])] (assoc s :cursor c)))) true)
              :else false)))})

(defn install! []
  (w/register-widget! :text-editor editor-spec)
  nil)