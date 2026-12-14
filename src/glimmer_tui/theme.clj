(ns glimmer-tui.theme
  "Tone-based styling for glimmer-tui, ported from nodecode's theme.lisp and
  backed by supports-color for terminal capability detection."
  (:require [glimmer-tui.color :as color]
            [supports-color.core :as sc]))

(def default-palette
  "Tone to style. fg/bg are palette indices or :default."
  {:default  {:fg color/default :bg color/default}
   :muted    {:fg 8}
   :accent   {:fg 12 :bold true}
   :success  {:fg 10}
   :warning  {:fg 11}
   :danger   {:fg 9 :bold true}
   :selected {:fg color/default :bg 4}
   :header   {:fg color/default :bg 4 :bold true}
   :footer   {:fg 8}})

(defn style-with
  "Override fields of a style map."
  [style & {:keys [fg bg bold dim]}]
  (cond-> style
    (some? fg)   (assoc :fg fg)
    (some? bg)   (assoc :bg bg)
    (some? bold) (assoc :bold bold)
    (some? dim)  (assoc :dim dim)))

(defn style-for-tone
  [tone & [palette]]
  (let [p (or palette default-palette)]
    (get p tone (:default p))))

(defn blend-rgb
  "Mix fg into bg by percent (0..100)."
  [fg bg percent]
  (let [p (/ percent 100.0)]
    (mapv (fn [f b] (int (+ b (* (- f b) p)))) fg bg)))

(defn relative-luminance
  [[r g b]]
  (let [f (fn [v] (let [x (/ v 255.0)]
                    (if (<= x 0.03928) (/ x 12.92)
                        (Math/pow (+ (/ x 12.92) 1.0) 2.4))))]
    (+ (* 0.2126 (f r)) (* 0.7152 (f g)) (* 0.0722 (f b)))))

(defn contrast-ratio-x100
  "WCAG contrast ratio x 100, as an integer."
  [a b]
  (let [la (relative-luminance a) lb (relative-luminance b)
        hi (if (> la lb) la lb)
        lo (if (> la lb) lb la)]
    (int (Math/round (* 100.0 (/ (+ hi 0.05) (+ lo 0.05)))))))

(defn dark-rgb-p
  [[r g b]]
  (< (relative-luminance [r g b]) 0.5))

(defn profile
  "supports-color detection mapped to glimmer-tui.color profile keywords."
  []
  (let [{:keys [level]} (sc/profile)]
    (cond
      (= 0 level) :mono
      (= 1 level) :ansi8
      :else       :ansi256)))

(defn theme
  "Polarity of the terminal background, for choosing palettes."
  []
  (:polarity (sc/theme)))

(defn dim-style
  "A style dimmed for secondary text: keep fg, drop bold, mark dim."
  [style]
  (-> style (dissoc :bold) (assoc :dim true)))

(defn shadow-style
  "A style for a drop-shadow / muted backdrop: fg to bright-black, no bold."
  [style]
  (-> style (dissoc :bold) (assoc :fg 8)))

(defn legible-rgb
  "Pick whichever of fg/bg reads better against the other, by WCAG contrast.
  Returns the fg candidate with the higher contrast ratio against bg."
  [fg bg]
  (let [cf (contrast-ratio-x100 fg bg)
        cb (contrast-ratio-x100 bg fg)]
    (if (>= cf cb) fg bg)))
