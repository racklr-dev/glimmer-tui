(ns glimmer-tui.curses-test
  "The ncurses screen, checked at the only seam a headless suite can reach: the
  calls its :cursor! makes. The ncurses bindings are stubbed into a log, so no
  native call happens — what ncurses then does with the physical cursor needs a
  real tty and is out of reach here.

  Why it matters: start! sets leaveok(win, 1), which tells ncurses it need not
  move the physical cursor to the window's cursor position after a refresh. A
  :cursor! that only calls wmove would then be inert — the caret sits wherever
  the last cell was painted. So placing a cursor clears leaveok first, and so
  does hiding one: a terminal that still draws a hidden cursor (issue #20) shows
  it wherever it was left."
  (:require [clojure.test :refer [deftest is]]
            [glimmer-tui.curses :as curses]
            [glimmer-tui.ffi :as c]
            [glimmer-tui.screen :as scr]
            [glimmer-tui.terminal :as term]))

(defn- cursor-call-log
  "Build an ncurses screen, run `f` against it, and return every leaveok / wmove
  / curs-set call it made as [name & args], in order. The bindings are redefined
  for the whole body because a screen's closures resolve them at call time."
  [f]
  (let [log (atom [])
        note (fn [name] (fn [& args] (swap! log conj (into [name] args)) 0))]
    (with-redefs [c/has-colors (constantly false)
                  c/tigetnum    (constantly 0)
                  c/leaveok     (note :leaveok)
                  c/wmove       (note :wmove)
                  c/curs-set    (note :curs-set)]
      (f (curses/ncurses-screen ::win)))
    @log))

(deftest placing-the-cursor-clears-leaveok-so-ncurses-honours-the-move
  (let [win ::win]
    (is (= [[:leaveok win 0] [:wmove win 0 6] [:curs-set 1]]
           (cursor-call-log #(scr/cursor! % 6 0 true)))
        "leaveok is cleared before the move, so doupdate lands the cursor")))

(deftest a-hidden-cursor-is-placed-not-left-where-painting-ended
  (let [win ::win]
    (is (= [[:leaveok win 0] [:wmove win 2 5] [:curs-set 0]]
           (cursor-call-log #(scr/cursor! % 5 2 false)))
        "hidden at the place it was given")
    (is (= [[:leaveok win 0] [:wmove win 0 6] [:curs-set 1]
            [:leaveok win 0] [:wmove win 0 6] [:curs-set 0]]
           (cursor-call-log #(do (scr/cursor! % 6 0 true) (scr/cursor! % nil nil false))))
        "given no place, hidden where the last caret was")
    (is (= [[:leaveok win 0] [:wmove win 0 0] [:curs-set 0]]
           (cursor-call-log #(scr/cursor! % nil nil false)))
        "never placed, hidden at the origin")))

(deftest start--enters-the-alternate-screen-before-ncurses-clears-it
  ;; start! writes the mode sequences through term/emit!; stubbing it logs the
  ;; exact byte stream, and stubbing initscr markers the order against the
  ;; ncurses calls. The alternate screen must be entered BEFORE initscr:
  ;; initscr clears the screen it lands on, and clearing the main screen would
  ;; blank the operator's shell instead of saving it.
  (let [log (atom [])
        note (fn [x] (fn [& _] (swap! log conj x) nil))]
    (with-redefs [curses/tty?         (constantly true)
                  curses/usable-term? (constantly true)
                  curses/terminfo-ok? (constantly true)
                  c/setlocale         (note :setlocale)
                  c/initscr           (fn [] (swap! log conj :initscr) ::win)
                  c/raw               (note :raw)
                  c/noecho            (note :noecho)
                  c/nonl              (note :nonl)
                  c/keypad            (note :keypad)
                  c/notimeout         (note :notimeout)
                  c/curs-set          (note :curs-set)
                  c/leaveok           (note :leaveok)
                  c/has-colors        (constantly false)
                  c/flushinp          (note :flushinp)
                  term/emit!          (fn [s] (swap! log conj [:emit s]))
                  term/detect!        (note :detect)]
      (curses/start!))
    (let [v (vec @log)
          i (fn [x] (.indexOf v x))]
      (is (some #{[:emit term/alt-screen-on]} v)
          "start! enters the alternate screen")
      (is (< (i [:emit term/alt-screen-on]) (i :initscr))
          "before initscr, so the clear lands on the alternate screen"))))

(deftest start--a-failure-after-entering-restores-the-main-screen
  ;; run! calls start! outside its finally, so a throw between entering the
  ;; alternate screen and returning the window would strand the operator on a
  ;; blank screen with no way back. The takeover must hand it back itself.
  (let [log (atom [])]
    (with-redefs [curses/tty?         (constantly true)
                  curses/usable-term? (constantly true)
                  curses/terminfo-ok? (constantly true)
                  c/setlocale         (fn [& _] nil)
                  c/initscr           (fn [] (throw (ex-info "boom" {})))
                  term/emit!          (fn [s] (swap! log conj s))]
      (is (thrown? Exception (curses/start!)))
      (is (= [term/alt-screen-on term/alt-screen-off] @log)
          "entered, then handed back when the takeover failed"))))

(deftest stop--restores-the-main-screen-after-ncurses-hands-it-back
  (let [log (atom [])
        note (fn [x] (fn [& _] (swap! log conj x) nil))]
    (with-redefs [c/isendwin (constantly false)
                  c/curs-set  (note :curs-set)
                  c/endwin    (fn [] (swap! log conj :endwin) nil)
                  term/emit!  (fn [s] (swap! log conj [:emit s]))]
      (curses/stop!))
    (let [v (vec @log)
          i (fn [x] (.indexOf v x))]
      (is (some #{[:emit term/alt-screen-off]} v)
          "stop! leaves the alternate screen")
      (is (< (i :endwin) (i [:emit term/alt-screen-off]))
          "after endwin, on the terminal ncurses has flushed and handed back"))))

(deftest the-ncurses-screen-keeps-a-frame-lane
  ;; The shadow lane: every write lands in a buffer-screen too, so the composed
  ;; frame can be read back on a real terminal — selection (glimmer-tui.selection)
  ;; reads screen/lines, and a copy reads what the screen shows. The bindings
  ;; are stubbed into no-ops: the lane is checked, not the glass.
  (let [win 7
        stub (constantly 0)]
    (with-redefs [c/has-colors  (constantly false)
                  c/tigetnum    (constantly 0)
                  c/getmaxx     (constantly 10)
                  c/getmaxy     (constantly 3)
                  c/werase      stub
                  c/wattrset    stub
                  c/mvwaddnstr  stub]
      (let [scr (curses/ncurses-screen win)]
        (scr/clear! scr)
        (scr/put! scr 0 0 "hi" {:fg :white})
        (scr/put! scr 3 1 "ab" nil)
        (is (= ["hi" "   ab" ""] (scr/lines scr)))
        (is (= "hi" (scr/text-at scr 0 0 2)))
        (is (= {:fg :white} (scr/style-at scr 0 0))
            "the lane keeps the style too")
        (scr/put! scr 9 9 "x" nil)
        (is (= ["hi" "   ab" ""] (scr/lines scr))
            "a write past the window clips, as ncurses clips it")
        (scr/put! scr 0 2 "\uD83D\uDC4Dx" nil)
        (is (= "\uD83D\uDC4Dx" (scr/text-at scr 0 2 3))
            "a wide glyph owns its cell and blanks the next")))))

(deftest the-frame-lane-follows-a-resize
  (let [win 7
        rows (atom 3)
        stub (constantly 0)]
    (with-redefs [c/has-colors  (constantly false)
                  c/tigetnum    (constantly 0)
                  c/getmaxx     (constantly 4)
                  c/getmaxy     (fn [_] @rows)
                  c/werase      stub
                  c/wattrset    stub
                  c/mvwaddnstr  stub]
      (let [scr (curses/ncurses-screen win)]
        (scr/clear! scr)
        (scr/put! scr 0 0 "ab" nil)
        (is (= ["ab" "" ""] (scr/lines scr)))
        (reset! rows 4)
        (scr/clear! scr)
        (scr/put! scr 0 3 "cd" nil)
        (is (= ["" "" "" "cd"] (scr/lines scr))
            "clear! at the new geometry rebuilds the lane")))))
(deftest escape-delay-is-short-unless-a-person-set-one
  (is (= 10 (curses/escape-delay {}))
      "a terminal writes a sequence in one go, so 10 ms is all a lone Escape costs")
  (is (= 10 (curses/escape-delay {"TERM" "xterm-256color"}))
      "an unrelated variable changes nothing")
  (is (= 10 (curses/escape-delay {"ESCDELAY" ""}))
      "an empty one is ignored by ncurses, so it is no wait of the person's")
  (is (nil? (curses/escape-delay {"ESCDELAY" "2500"}))
      "ESCDELAY in the environment means initscr read a value worth keeping"))
