(ns glimmer-tui.widgets.sheet
  "A modal sheet: an overlay that traps focus, paints a dimmed backdrop, and
  pops LIFO. Ported from nodecode's dialog.lisp focus-trap and backdrop rules.

  A sheet is an :overlay container with :modal true, so the renderer's focus
  scope (core.clj focus-scope) already confines Tab to it and Esc closes the
  topmost one — stacked sheets therefore pop last-in-first-out for free. The
  only addition over a plain :overlay is the dimmed backdrop: the sheet fills
  the whole screen with a dim tone before painting its own panel, so the form
  underneath reads as greyed-out rather than simply covered."
  (:require [glimmer-tui.screen :as scr]
            [glimmer-tui.widget :as w]))

(def sheet-spec
  {:container :overlay
   :measure (fn [_ _] {:w 0 :h 0})
   :paint (fn [screen rect props _ _]
            ;; dim the whole screen behind the sheet, then paint the panel
            (let [[cols rows] (scr/size screen)
                  st (w/style props)]
              (scr/fill! screen 0 0 cols rows {:fg 8 :bg st})
              (doseq [i (range (:h rect))]
                (scr/fill! screen (:x rect) (+ (:y rect) i) (:w rect) st))))})

(defn install! []
  (w/register-widget! :sheet sheet-spec)
  nil)