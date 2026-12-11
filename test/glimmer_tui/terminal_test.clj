(ns glimmer-tui.terminal-test
  "Terminal-protocol surface, headless: OSC 52 clipboard, notification
  sequences, capability detection, synchronized-output markers."
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.string :as str]
            [glimmer-tui.terminal :as term]))

(def esc (char 27))
(def bel (char 7))
(def st  (str esc (char 92)))
(def osc52-header (str esc "]52;c;"))

(deftest copy-sequence-is-osc-52
  (let [s (term/copy-sequence "hi")]
    (is (str/starts-with? s osc52-header))
    (is (= "aGk=" (subs s (count osc52-header) (- (count s) 2))))
    (is (= st (subs s (- (count s) 2)))))
  (testing "non-ascii payloads are UTF-8 encoded before base64"
    (let [s (term/copy-sequence "hé")]
      (is (= "aMOp" (subs s (count osc52-header) (- (count s) 2))))))
  (testing "newlines survive"
    (let [s (term/copy-sequence (str "a" (char 10) "b"))]
      (is (= "YQpi" (subs s (count osc52-header) (- (count s) 2)))))))

(deftest notify-sequence-per-family
  (testing "kitty sends OSC 99 title + body"
    (is (= (str esc "]99;;done;all green" bel)
           (term/notify-sequence :osc99 "done" "all green"))))
  (testing "iTerm2/WezTerm send OSC 777"
    (is (= (str esc "]777;notify;done;all green" bel)
           (term/notify-sequence :osc777 "done" "all green"))))
  (testing "fallback sends OSC 9 title only"
    (is (= (str esc "]9;done" bel)
           (term/notify-sequence :osc9 "done" "all green"))))
  (testing "title control chars and semicolons are sanitized"
    (is (= (str esc "]9;done, ok" bel)
           (term/notify-sequence :osc9 (str "done; ok" (char 10)) "ignored")))))

(deftest parse-probe-identifies-families
  (let [reply (fn [id] (vec (concat [27 91 62 124] (map int id) [27 92])))]
    (is (= :kitty (term/parse-probe (reply "kitty(0.32.0)"))))
    (is (= :iterm2 (term/parse-probe (reply "iTerm2 3.5.0"))))
    (is (= :wezterm (term/parse-probe (reply "WezTerm 20240203-110809"))))
    (is (= :xterm (term/parse-probe (reply "XTerm(390)"))))
    (is (= :tmux (term/parse-probe (reply "tmux 3.4"))))
    (is (= :unknown (term/parse-probe [1 2 3])))))

(deftest capabilities-for-chooses-notification
  (is (= :osc99 (:notify (term/capabilities-for :kitty))))
  (is (= :osc777 (:notify (term/capabilities-for :iterm2))))
  (is (= :osc777 (:notify (term/capabilities-for :wezterm))))
  (is (= :osc9 (:notify (term/capabilities-for :unknown))))
  (is (true? (:sync-output (term/capabilities-for :unknown))))
  (is (true? (:clipboard (term/capabilities-for :unknown)))))

(deftest sync-markers
  (is (= (str esc "[?2026h") term/sync-on))
  (is (= (str esc "[?2026l") term/sync-off)))

(deftest alt-screen-markers
  (testing "entering saves the main screen and switches to the alternate"
    (is (= (str esc "[?1049h") term/alt-screen-on)))
  (testing "leaving restores the main screen the terminal saved"
    (is (= (str esc "[?1049l") term/alt-screen-off))))

(deftest mouse-tracking-markers
  (testing "off is the three modes reset, SGR first so the decoder stops cleanly"
    (is (= (str esc "[?1006l" esc "[?1002l" esc "[?1000l")
           term/mouse-tracking-off)))
  (testing "on is buttons, drag, and SGR reporting"
    (is (= (str esc "[?1000h" esc "[?1002h" esc "[?1006h")
           term/mouse-tracking-on)))
  (testing "the sequence chooser answers per mode, defaulting to off"
    (is (= term/mouse-tracking-off (term/mouse-tracking-sequence :off)))
    (is (= term/mouse-tracking-on (term/mouse-tracking-sequence :on)))
    (is (= term/mouse-tracking-off (term/mouse-tracking-sequence :whatever)))))

(deftest set-mouse-tracking-is-a-no-op-off-a-tty
  ;; Headless: stdout is a pipe, so the fold writes nothing and returns nil.
  ;; The sequence contract is tested above; here only that the toggle is safe.
  (is (nil? (term/set-mouse-tracking! :off)))
  (is (nil? (term/set-mouse-tracking! :on))))


(deftest title-sequence-is-osc-0-with-st
  (testing "the payload is terminated by ST, the tmux-friendly canonical form"
    (let [s (term/title-sequence "faraday: thinking")]
      (is (str/starts-with? s (str esc "]0;")))
      (is (= st (subs s (- (count s) 2))))
      (is (= "faraday: thinking"
             (subs s (count (str esc "]0;")) (- (count s) 2))))))
  (testing "BEL is not used as the terminator"
    (is (not (str/ends-with? (term/title-sequence "t") (str "t" bel))))))

(deftest title-sequence-sanitizes-the-payload
  (testing "control bytes cannot close the sequence early"
    ;; the dirge hazard: a tool name smuggling BEL/ESC would end the OSC and
    ;; leave the remainder to be decoded as further escape sequences
    (is (= (str esc "]0;evil[31m" st)
           (term/title-sequence (str "evil" (char 7) (char 27) "[31m"))))
    (is (= (str esc "]0;oknope" st)
           (term/title-sequence (str "ok" (char 10) "nope")))))
  (testing "U+009C (the single-character ST) is dropped too"
    (is (= (str esc "]0;t" st)
           (term/title-sequence (str "t" (char 156))))))
  (testing "an all-control title degrades to the empty title, not a crash"
    (is (= (str esc "]0;" st) (term/title-sequence (str (char 7) (char 27))))))
  (testing "a nil title is the empty title"
    (is (= (str esc "]0;" st) (term/title-sequence nil))))
  (testing "long titles are clipped to title-limit"
    (is (= term/title-limit
           (count (subs (term/title-sequence (apply str (repeat 200 "x")))
                        (count (str esc "]0;"))
                        (- (count (term/title-sequence (apply str (repeat 200 "x")))) 2)))))))

(deftest reset-title-sequence-releases-the-title
  (is (= (str esc "]0;" st) (term/reset-title-sequence))))

(deftest set-title-is-a-no-op-off-a-tty
  ;; Headless: stdout is a pipe, so nothing is written and both return nil. The
  ;; sequence contract is tested above; here only that the emitters are safe.
  (is (nil? (term/set-title! "faraday: thinking")))
  (is (nil? (term/reset-title!))))
