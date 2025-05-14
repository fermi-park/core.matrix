(ns clojure.core.matrix.fft
  "Efficient Fast Fourier Transform implementation for core.matrix."
  (:require [clojure.core.matrix :as m]
            [clojure.core.matrix.protocols :as mp]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* true)

;; Recursive in-place Cooley-Tukey FFT algorithm
;; This implementation is memory-efficient and avoids unnecessary allocations

(defn- bit-reverse-indices
  "Generates bit-reversed indices for the FFT."
  [^long n]
  (let [bits (long (Math/round (/ (Math/log n) (Math/log 2))))
        indices (int-array n)]
    (loop [i (int 0)]
      (if (< i n)
        (let [rev (loop [j (int 0)
                         rev (int 0)
                         i-val (int i)]
                    (if (< j bits)
                      (recur (inc j)
                             (bit-or (bit-shift-left rev 1)
                                     (bit-and i-val 1))
                             (bit-shift-right i-val 1))
                      rev))]
          (aset indices i rev)
          (recur (inc i)))
        indices))))

(defn- reorder-input!
  "Reorders input array in-place using bit-reversed indices."
  [^doubles real ^doubles imag ^ints indices ^long n]
  (loop [i (int 0)]
    (when (< i n)
      (let [r (aget indices i)]
        (when (< i r)
          (let [temp-r (aget real i)
                temp-i (aget imag i)]
            (aset real i (aget real r))
            (aset imag i (aget imag r))
            (aset real r temp-r)
            (aset imag r temp-i)))
        (recur (inc i))))))

(defn- in-place-fft!
  "Performs an in-place FFT on real and imaginary arrays."
  [^doubles real ^doubles imag ^long n ^boolean inverse]
  (let [indices (bit-reverse-indices n)]
    ;; Reorder input using bit-reversed indices
    (reorder-input! real imag indices n)
    
    ;; Perform Cooley-Tukey FFT algorithm
    (loop [step (int 1)]
      (let [step2 (* 2 step)]
        (when (<= step2 n)
          ;; Compute angle factor based on step size
          (let [delta-angle (if inverse 
                              (/ Math/PI step) 
                              (/ (- Math/PI) step))]
            ;; Process each butterfly group
            (loop [group (int 0)]
              (when (< group step)
                (let [angle (* (double group) delta-angle)
                      cos-val (Math/cos angle)
                      sin-val (Math/sin angle)]
                  ;; Process butterflies within each group
                  (loop [pair (int group)]
                    (when (< pair n)
                      (let [match (+ pair step)
                            tr (- (* (aget real match) cos-val) 
                                 (* (aget imag match) sin-val))
                            ti (+ (* (aget real match) sin-val)
                                 (* (aget imag match) cos-val))
                            match-r (- (aget real pair) tr)
                            match-i (- (aget imag pair) ti)]
                        ;; Update real and imaginary arrays in-place
                        (aset real pair (+ (aget real pair) tr))
                        (aset imag pair (+ (aget imag pair) ti))
                        (aset real match match-r)
                        (aset imag match match-i))
                      (recur (+ pair step2))))
                  (recur (inc group)))))
            ;; Next step in the recursion
            (recur step2)))))
    
    ;; For inverse FFT, scale the results
    (when inverse
      (let [scale (/ 1.0 n)]
        (loop [i (int 0)]
          (when (< i n)
            (aset real i (* (aget real i) scale))
            (aset imag i (* (aget imag i) scale))
            (recur (inc i))))))
    
    ;; Return the modified arrays
    [real imag]))

(defn- ensure-power-of-two
  "Ensures the length is a power of two, returning the next power if not."
  [^long n]
  (let [power (Math/ceil (/ (Math/log n) (Math/log 2)))]
    (long (Math/pow 2 power))))

(defn- prepare-arrays
  "Prepares real and imaginary arrays from input vector, padding to power of two if needed."
  [v zero-pad?]
  (let [data (m/to-double-array v)
        orig-size (alength data)
        n (if zero-pad? (ensure-power-of-two orig-size) orig-size)
        real (double-array n)
        imag (double-array n)]
    ;; Copy data to real array
    (System/arraycopy data 0 real 0 orig-size)
    [real imag n]))

(defn fft
  "Computes the Fast Fourier Transform of a vector.
   Returns a vector of complex numbers represented as [real imag] vectors.
   
   Options:
     :inverse    - if true, computes the inverse FFT (default: false)
     :zero-pad   - if true, pads to next power of 2 for efficiency (default: true)
   "
  [v & {:keys [inverse zero-pad] :or {inverse false zero-pad true}}]
  (let [[real imag n] (prepare-arrays v zero-pad)
        [real-out imag-out] (in-place-fft! real imag n inverse)]
    
    ;; Convert back to vector of complex numbers
    (mapv (fn [r i] [r i]) real-out imag-out)))

(defn power-spectrum
  "Computes the power spectrum of a vector (magnitude squared of FFT).
   Returns a vector of power values.
   
   Options:
     :zero-pad   - if true, pads to next power of 2 for efficiency (default: true)
   "
  [v & {:keys [zero-pad] :or {zero-pad true}}]
  (let [fft-result (fft v :zero-pad zero-pad)]
    (mapv (fn [[r i]] (+ (* r r) (* i i))) fft-result)))

(defn magnitude
  "Computes the magnitude spectrum of a vector (magnitude of FFT).
   Returns a vector of magnitude values.
   
   Options:
     :zero-pad   - if true, pads to next power of 2 for efficiency (default: true)
   "
  [v & {:keys [zero-pad] :or {zero-pad true}}]
  (let [fft-result (fft v :zero-pad zero-pad)]
    (mapv (fn [[r i]] (Math/sqrt (+ (* r r) (* i i)))) fft-result)))

(defn phase
  "Computes the phase spectrum of a vector (phase angle of FFT).
   Returns a vector of phase values in radians.
   
   Options:
     :zero-pad   - if true, pads to next power of 2 for efficiency (default: true)
   "
  [v & {:keys [zero-pad] :or {zero-pad true}}]
  (let [fft-result (fft v :zero-pad zero-pad)]
    (mapv (fn [[r i]] (Math/atan2 i r)) fft-result)))

(defn ifft
  "Computes the Inverse Fast Fourier Transform.
   Input should be a vector of complex numbers represented as [real imag] vectors.
   
   Options:
     :zero-pad   - if true, pads to next power of 2 for efficiency (default: true)
   "
  [complex-vec & {:keys [zero-pad] :or {zero-pad true}}]
  (let [n (if zero-pad 
            (ensure-power-of-two (count complex-vec))
            (count complex-vec))
        real (double-array n)
        imag (double-array n)]
    
    ;; Extract real and imaginary parts
    (dotimes [i (count complex-vec)]
      (let [[r i] (nth complex-vec i)]
        (aset real i (double r))
        (aset imag i (double i))))
    
    ;; Compute inverse FFT
    (let [[real-out imag-out] (in-place-fft! real imag n true)]
      (mapv (fn [r i] [r i]) real-out imag-out))))

(defn real-ifft
  "Computes the Inverse Fast Fourier Transform and returns only the real part.
   Input should be a vector of complex numbers represented as [real imag] vectors.
   
   Options:
     :zero-pad   - if true, pads to next power of 2 for efficiency (default: true)
   "
  [complex-vec & {:keys [zero-pad] :or {zero-pad true}}]
  (mapv first (ifft complex-vec :zero-pad zero-pad)))