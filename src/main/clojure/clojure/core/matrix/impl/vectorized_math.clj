(ns clojure.core.matrix.impl.vectorized-math
  "Utilities for vectorized mathematical operations."
  (:require [clojure.core.matrix.macros :refer [error c-for]]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* true)

;; Vectorized operations that can be applied to arrays in bulk
;; These are optimized for contiguous arrays to maximize performance

(defn vectorized-add-double 
  "Add arrays elementwise: dest = a + b"
  [^doubles dest ^doubles a ^doubles b ^long start ^long length]
  (c-for [i (long start) (< i (+ start length)) (inc i)]
    (aset dest i (+ (aget a i) (aget b i))))
  dest)

(defn vectorized-add-scale-double
  "Add and scale arrays elementwise: dest = a + (b * scale)"
  [^doubles dest ^doubles a ^doubles b ^double scale ^long start ^long length]
  (c-for [i (long start) (< i (+ start length)) (inc i)]
    (aset dest i (+ (aget a i) (* (aget b i) scale))))
  dest)

(defn vectorized-multiply-double 
  "Multiply arrays elementwise: dest = a * b"
  [^doubles dest ^doubles a ^doubles b ^long start ^long length]
  (c-for [i (long start) (< i (+ start length)) (inc i)]
    (aset dest i (* (aget a i) (aget b i))))
  dest)

(defn vectorized-subtract-double 
  "Subtract arrays elementwise: dest = a - b"
  [^doubles dest ^doubles a ^doubles b ^long start ^long length]
  (c-for [i (long start) (< i (+ start length)) (inc i)]
    (aset dest i (- (aget a i) (aget b i))))
  dest)

(defn vectorized-scale-double 
  "Scale array by constant: dest = a * scale"
  [^doubles dest ^doubles a ^double scale ^long start ^long length]
  (c-for [i (long start) (< i (+ start length)) (inc i)]
    (aset dest i (* (aget a i) scale)))
  dest)

(defn vectorized-fill-double 
  "Fill array with a constant value"
  [^doubles dest ^double value ^long start ^long length]
  (c-for [i (long start) (< i (+ start length)) (inc i)]
    (aset dest i value))
  dest)

(defn vectorized-pow-double 
  "Raise each element to a power: dest = a^exponent"
  [^doubles dest ^doubles a ^double exponent ^long start ^long length]
  (c-for [i (long start) (< i (+ start length)) (inc i)]
    (aset dest i (Math/pow (aget a i) exponent)))
  dest)

(defn vectorized-abs-double 
  "Take the absolute value of each element"
  [^doubles dest ^doubles a ^long start ^long length]
  (c-for [i (long start) (< i (+ start length)) (inc i)]
    (aset dest i (Math/abs (aget a i))))
  dest)

(defn vectorized-sqrt-double 
  "Take the square root of each element"
  [^doubles dest ^doubles a ^long start ^long length]
  (c-for [i (long start) (< i (+ start length)) (inc i)]
    (aset dest i (Math/sqrt (aget a i))))
  dest)

(defn vectorized-divide-double 
  "Divide arrays elementwise: dest = a / b"
  [^doubles dest ^doubles a ^doubles b ^long start ^long length]
  (c-for [i (long start) (< i (+ start length)) (inc i)]
    (aset dest i (/ (aget a i) (aget b i))))
  dest)

(defn vectorized-exp-double 
  "Compute exponential of each element: dest = e^a"
  [^doubles dest ^doubles a ^long start ^long length]
  (c-for [i (long start) (< i (+ start length)) (inc i)]
    (aset dest i (Math/exp (aget a i))))
  dest)

(defn vectorized-log-double 
  "Compute natural logarithm of each element: dest = ln(a)"
  [^doubles dest ^doubles a ^long start ^long length]
  (c-for [i (long start) (< i (+ start length)) (inc i)]
    (aset dest i (Math/log (aget a i))))
  dest)

(defn vectorized-sin-double 
  "Compute sine of each element: dest = sin(a)"
  [^doubles dest ^doubles a ^long start ^long length]
  (c-for [i (long start) (< i (+ start length)) (inc i)]
    (aset dest i (Math/sin (aget a i))))
  dest)

(defn vectorized-cos-double 
  "Compute cosine of each element: dest = cos(a)"
  [^doubles dest ^doubles a ^long start ^long length]
  (c-for [i (long start) (< i (+ start length)) (inc i)]
    (aset dest i (Math/cos (aget a i))))
  dest)

(defn vectorized-tan-double 
  "Compute tangent of each element: dest = tan(a)"
  [^doubles dest ^doubles a ^long start ^long length]
  (c-for [i (long start) (< i (+ start length)) (inc i)]
    (aset dest i (Math/tan (aget a i))))
  dest)

;; Function to determine if arrays are contiguous (packed) and can use vectorized operations
(defn is-contiguous-double? 
  "Returns true if the ndarray is contiguous in memory."
  [shape strides]
  (let [ndims (alength shape)]
    (if (== ndims 0)
      true
      (let [expected-stride (int 1)
            expected-strides (int-array ndims)]
        ;; Calculate expected strides for contiguous array
        (aset expected-strides (dec ndims) expected-stride)
        (loop [i (- ndims 2)]
          (if (>= i 0)
            (do
              (aset expected-strides i (* (aget expected-strides (inc i)) 
                                         (aget shape (inc i))))
              (recur (dec i)))
            ;; Check if actual strides match expected strides
            (loop [i 0]
              (if (< i ndims)
                (if (== (aget strides i) (aget expected-strides i))
                  (recur (inc i))
                  false)
                true))))))))