(ns glimmer-tui.selection
  "The one selection region, reduced from nodecode's mouse suite: a mark
  belongs to the composed frame, not to any region of it — every row the app
  paints is markable the day it is painted, because nothing here names a
  region. Coordinates are screen cells [x y], 0-based, exactly as the decoded
  mouse events carry them and as screen/lines answers them.

  Every function is a pure state transition over the selection map, so the
  app owns when to persist it (an atom, a re-frame cursor, whatever the app
  already has) and the loop owns when to fold it. The pointers a copy reads
  and the spans an overlay wash paints come from the same rows of the same
  frame, by construction: selected-text and mark-spans cut the very strings
  the screen shows.

  Reduced from nodecode's mouse.lisp: the wide-character column walk and the
  wrapped-line joints are the ChatShell's business — feed screen/lines, whose
  wide-glyph tails are already gone, and columns are display columns. What
  stays is the gesture ladder (press, double-click word, drag, release), the
  reading-order normalization that makes an upward drag read the same text
  as a downward one, and the right-trim that keeps the screen's padding out
  of the copy."
  (:require [clojure.string :as str]))

(def ^:private double-click-ms
  "Two presses of one cell this close are a double-click; a match consumes
  the pair, so a triple click starts a fresh cycle."
  400)

(defn- word-char-p
  "Whether ch belongs to a selectable word: a letter or digit of any script,
  an underscore, or any non-ASCII character — a Unicode word or an identifier
  stays whole."
  [ch]
  (or (Character/isLetterOrDigit ch)
      (= ch \_)
      (>= (int ch) 128)))

(defn word-span-at
  "[start end), character indices, of the word run around INDEX in TEXT;
  end exclusive. nil when INDEX holds a separator or sits past the end."
  [text index]
  (when (and (integer? index) (<= 0 index) (< index (count text))
             (word-char-p (nth text index)))
    [(or (some (fn [i] (when-not (word-char-p (nth text i)) (inc i)))
               (range (dec index) -1 -1))
         0)
     (or (some (fn [i] (when-not (word-char-p (nth text i)) i))
               (range index (count text)))
         (count text))]))

(defn- fresh-anchor [x y now-ms]
  {:anchor [x y] :active [x y] :dragging? true :span? false
   :last-click {:x x :y y :at-ms now-ms}})

(defn press
  "A left press at (x y) at now-ms: anchor the mark there and arm the drag.
  A second press on the same cell within double-click-ms selects instead the
  word under the pointer — both ends in, drag disarmed — or, on a separator,
  falls back to a plain re-anchor."
  [state x y now-ms frame-lines]
  (let [prev (:last-click state)]
    (if (and prev (= x (:x prev)) (= y (:y prev))
             (<= (- now-ms (:at-ms prev)) double-click-ms))
      (if-let [[ws we] (word-span-at (get frame-lines y "") x)]
        {:anchor [ws y] :active [(dec we) y]
         :dragging? false :span? true :last-click nil}
        (fresh-anchor x y now-ms))
      (fresh-anchor x y now-ms))))

(defn drag-to
  "Move the mark's active end to (x y) while the button is held. A drag that
  is not armed — after a release, or over a word selection — does nothing."
  [state x y]
  (if (:dragging? state)
    (let [active [x y]]
      (assoc state :active active :span? (not= (:anchor state) active)))
    state))

(defn release
  "End the drag. The mark, if any, stays for the copy — the app decides when
  to clear it."
  [state]
  (assoc state :dragging? false))

(defn selection?
  "Whether a mark stands: a drag that spanned cells, or a word a double-click
  selected (a one-cell word marks too)."
  [state]
  (boolean (:span? state)))

(defn- ordered-cells
  "[[first last]] in reading order: the row-topped cell first, so an upward
  drag reads the same text as a downward one."
  [state]
  (let [[ax ay] (:anchor state) [bx by] (:active state)]
    (if (or (< ay by) (and (= ay by) (< ax bx)))
      [[ax ay] [bx by]]
      [[bx by] [ax ay]])))

(defn- cut
  "ROW cut to display columns FROM..TO, both in, clamped to the row and
  right-trimmed — the words the screen shows, without its padding."
  [row from to]
  (let [n (count row)
        lo (max 0 (min from n))
        hi (max lo (min (inc to) n))]
    (str/trimr (subs row lo hi))))

(defn selected-text
  "The marked text as a copy reads it: rows in reading order, the first cut
  from its anchor column to the row's end, middles whole, the last up to its
  active column, joined with newlines. nil when nothing is marked."
  [state frame-lines]
  (when (selection? state)
    (let [[[fx fy] [tx ty]] (ordered-cells state)
          fy (max 0 (min fy (dec (count frame-lines))))
          ty (max 0 (min ty (dec (count frame-lines))))]
      (str/join "\n"
        (map-indexed
          (fn [k row]
            (let [y (+ fy k)
                  last-row? (= k (- ty fy))]
              (cond
                (= fy ty) (cut row fx tx)
                (zero? k) (cut row fx (dec (count row)))
                last-row? (cut row 0 tx)
                :else     (cut row 0 (dec (count row))))))
          (subvec frame-lines fy (inc ty)))))))

(defn mark-spans
  "The marked cells as [row from to] triples in reading order, both ends
  included and clamped to each row — what an overlay wash paints. [] when
  nothing is marked."
  [state frame-lines]
  (if (selection? state)
    (let [[[fx fy] [tx ty]] (ordered-cells state)
          fy (max 0 (min fy (dec (count frame-lines))))
          ty (max 0 (min ty (dec (count frame-lines))))]
      (vec (map-indexed
             (fn [k row]
               (let [y (+ fy k)
                     last-row? (= k (- ty fy))]
                 (cond
                   (= fy ty) [y fx tx]
                   (zero? k) [y fx (dec (count row))]
                   last-row? [y 0 tx]
                   :else     [y 0 (dec (count row))])))
             (subvec frame-lines fy (inc ty)))))
    []))
