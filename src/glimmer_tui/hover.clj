(ns glimmer-tui.hover
  "Hover model, ported from nodecode's mouse.lisp hover-seg idea.

  A mouse-move hit-tests the laid-out snapshot and records the id of the
  innermost focusable node under the pointer in an atom. Widgets read that atom
  and render a :hover tone when their id matches, so a button lights up under
  the cursor without any repaint bookkeeping beyond the normal event loop.

  Context keymaps: bindings resolve per focused widget (core.clj bindings-for
  already does this), and hint-segs turns a binding list into the segment row a
  help band renders — the steer-key-segs/ask-key-segs idea."
  (:require [glimmer-tui.widget :as w]))

(defn make-hover
  "A fresh hover atom: nil means nothing is hovered."
  []
  (atom nil))

(defn move!
  "Hit-test (x, y) against `snapshot` and record the hovered id. Returns the id."
  [hover snapshot x y]
  (let [id (:id (w/hit snapshot x y))]
    (reset! hover id)
    id))

(defn hovered?
  "Whether the node with id `id` is the hovered one."
  [hover id]
  (= id @hover))

(defn hover-style
  "The style to use for a node when hovered: its tone with :bold added."
  [style hovered?]
  (if hovered? (assoc style :bold true) style))

(defn hint-segs
  "A help-band row from bindings: [[action label] …] as segments, each label
  prefixed with its action in a muted tone. This is what a :help widget or a
  footer band renders for the active keymap."
  [bindings]
  (mapv (fn [[action label]] [label :muted]) bindings))