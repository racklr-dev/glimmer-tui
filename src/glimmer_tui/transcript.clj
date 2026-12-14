(ns glimmer-tui.transcript
  "Append-only transcript bands, ported from nodecode's history.lisp.

  A transcript is a vector of blocks (each a map with :id and :content). New
  blocks are appended; the view scrolls to the bottom by default (stick-to-bottom)
  and only stops sticking when the user scrolls up. scrollback! returns the
  visible window of blocks given a viewport height in rows.

  This is the band model: blocks are append-only, the scroll offset is a state
  atom, and stick-to-bottom is a flag that resets when new content arrives."
  (:require [glimmer-tui.widget :as w]))

(defn make-transcript
  "A fresh transcript state: empty blocks, offset 0, stick true."
  []
  {:blocks [] :offset 0 :stick true})

(defn append!
  "Append a block, keeping stick-to-bottom if it was set."
  [state block]
  (let [nb (conj (:blocks state) block)]
    (assoc state :blocks nb
                 :offset (if (:stick state) (max 0 (dec (count nb))) (:offset state)))))

(defn scroll-up!
  "Scroll up by n rows, clearing stick-to-bottom."
  [state n]
  (assoc state :offset (max 0 (- (:offset state) n)) :stick false))

(defn scroll-down!
  "Scroll down by n rows, re-sticking when at the bottom."
  [state n]
  (let [max-off (max 0 (dec (count (:blocks state))))
        no (min max-off (+ (:offset state) n))]
    (assoc state :offset no :stick (= no max-off))))

(defn scrollback!
  "The visible window of blocks for a viewport of `h` rows."
  [state h]
  (let [blocks (:blocks state)
        off (:offset state)
        start (max 0 (- off h))]
    (vec (take h (drop start blocks)))))

(defn install! []
  nil)