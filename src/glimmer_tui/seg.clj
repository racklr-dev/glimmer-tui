(ns glimmer-tui.seg
  "Segment-based row painting, ported from nodecode's paint.lisp.

  A row is a vector of segments: [text tone & {:keys [fg bg bold dim]}].
  Painting a row clips to the row's width and paints each segment with its
  style resolved through glimmer-tui.theme, so a row never writes past its
  column and a tone change mid-row is just the next segment's style.

  A chrome band (header/footer/status) is a row painted against a full-width
  rect with a background tone; guard-row! asserts a band never exceeds the
  frame width, which is frame.lisp's frame-guard-breach idea as a dev check."
  (:require [glimmer-tui.screen :as scr]
            [glimmer-tui.theme :as theme]
            [glimmer-tui.color :as color]))

(defn seg-text
  "The text of a segment (first element)."
  [seg]
  (nth seg 0))

(defn seg-tone
  "The tone of a segment (second element), or :default."
  [seg]
  (or (nth seg 1 nil) :default))

(defn seg-style
  "The style map of a segment: tone style merged with any explicit overrides."
  [seg palette]
  (let [base (theme/style-for-tone (seg-tone seg) palette)
        opts (when (map? (nth seg 2 nil)) (nth seg 2))]
    (if opts (apply theme/style-with base (apply concat opts)) base)))

(defn row-width
  "Total display width of a row (sum of segment text lengths)."
  [row]
  (reduce + (map (comp count seg-text) row)))

(defn clip-row
  "Truncate `row` so its total width is at most `w`, dropping whole segments
  that no longer fit and cutting the last one that straddles the edge."
  [row w]
  (loop [segs row out [] used 0]
    (if (or (empty? segs) (>= used w))
      out
      (let [s (first segs)
            t (seg-text s)
            room (- w used)]
        (if (>= (count t) room)
          (conj out (vec (assoc s 0 (subs t 0 room))))
          (recur (rest segs) (conj out s) (+ used (count t))))))))

(defn paint-row!
  "Paint `row` onto `screen` at (x, y), clipped to `w` columns. Returns the
  number of columns actually written."
  [screen x y row w palette]
  (let [segs (clip-row row w)
        written (atom 0)]
    (doseq [s segs]
      (let [t (seg-text s)
            st (seg-style s palette)
            fg (:fg st color/default)
            bg (:bg st color/default)]
        (scr/put! screen x (+ @written y) t {:fg fg :bg bg
                                             :bold (:bold st) :dim (:dim st)})
        (swap! written + (count t))))
    @written))

(defn guard-row!
  "Dev-mode frame guard: a band row must not exceed the frame width. Returns
  nil when fine, or an explanatory string when it breaches."
  [row frame-w]
  (let [w (row-width row)]
    (when (> w frame-w)
      (str "frame guard breach: row width " w " > frame width " frame-w))))

(defn band
  "A chrome band row: one segment spanning the full width with a tone style."
  [text tone & opts]
  (vec (concat [text tone] (when (seq opts) [opts]))))