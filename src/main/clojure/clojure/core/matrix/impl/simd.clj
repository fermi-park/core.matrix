(ns clojure.core.matrix.impl.simd
  "SIMD-optimized implementations for core.matrix operations.
   
   This namespace provides vectorized implementations of element-wise operations
   that can leverage modern SIMD instructions for improved performance on large arrays.
   
   Requires JDK 16+ for Vector API support, with fallback to optimized scalar implementations."
  (:require [clojure.core.matrix.protocols :as mp]
            [clojure.core.matrix.macros :refer [error]])
  (:import [java.util.concurrent ForkJoinPool RecursiveTask]
           [java.util Arrays]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

;; ===================================================================================
;; SIMD Configuration and Detection
;; ===================================================================================

(defn- vector-api-available?
  "Check if the Java Vector API is available (JDK 16+)"
  []
  (try
    (Class/forName "jdk.incubator.vector.DoubleVector")
    true
    (catch ClassNotFoundException _
      false)))

(def ^:private simd-available (vector-api-available?))

(def ^:private simd-threshold 
  "Minimum array size where SIMD optimization provides benefit"
  64)

(def ^:private parallel-threshold
  "Minimum array size for parallel processing"
  1024)

;; ===================================================================================
;; Vectorized Math Operations
;; ===================================================================================

(when simd-available
  ;; Import Vector API classes when available
  (import '[jdk.incubator.vector DoubleVector VectorSpecies VectorOperators]))

(defn- simd-element-map-unary
  "SIMD-optimized unary element-wise operation using Vector API"
  [^doubles arr f]
  (if-not simd-available
    ;; Fallback to optimized scalar implementation
    (let [len (alength arr)
          ^doubles result (double-array len)]
      (loop [i 0]
        (when (< i len)
          (aset result i (double (f (aget arr i))))
          (recur (inc i))))
      result)
    
    ;; Vector API implementation
    (let [len (alength arr)
          ^doubles result (double-array len)
          species (DoubleVector/SPECIES_PREFERRED)
          loop-bound (.loopBound species len)]
      
      ;; Process vector-sized chunks
      (loop [i 0]
        (when (< i loop-bound)
          (let [vector (.fromArray species arr i)
                processed (case f
                             abs     (.abs vector)
                             sqrt    (.sqrt vector)
                             sin     (.sin vector)
                             cos     (.cos vector)
                             exp     (.exp vector)
                             log     (.log vector)
                             ;; For custom functions, fall back to scalar
                             (throw (UnsupportedOperationException. 
                                     "Custom functions not yet supported in SIMD")))]
            (.intoArray processed result i)
            (recur (+ i (.length species))))))
      
      ;; Process remaining elements
      (loop [i loop-bound]
        (when (< i len)
          (aset result i (double (f (aget arr i))))
          (recur (inc i))))
      
      result)))

(defn- simd-element-map-binary
  "SIMD-optimized binary element-wise operation using Vector API"
  [^doubles arr1 ^doubles arr2 f]
  (let [len (alength arr1)]
    (when-not (== len (alength arr2))
      (error "Arrays must have same length"))
    
    (if-not simd-available
      ;; Fallback to optimized scalar implementation
      (let [^doubles result (double-array len)]
        (loop [i 0]
          (when (< i len)
            (aset result i (double (f (aget arr1 i) (aget arr2 i))))
            (recur (inc i))))
        result)
      
      ;; Vector API implementation
      (let [^doubles result (double-array len)
            species (DoubleVector/SPECIES_PREFERRED)
            loop-bound (.loopBound species len)]
        
        ;; Process vector-sized chunks
        (loop [i 0]
          (when (< i loop-bound)
            (let [v1 (.fromArray species arr1 i)
                  v2 (.fromArray species arr2 i)
                  processed (case f
                              +    (.add v1 v2)
                              -    (.sub v1 v2)
                              *    (.mul v1 v2)
                              /    (.div v1 v2)
                              min  (.min v1 v2)
                              max  (.max v1 v2)
                              ;; For custom functions, fall back to scalar
                              (throw (UnsupportedOperationException. 
                                     "Custom functions not yet supported in SIMD")))]
              (.intoArray processed result i)
              (recur (+ i (.length species))))))
        
        ;; Process remaining elements
        (loop [i loop-bound]
          (when (< i len)
            (aset result i (double (f (aget arr1 i) (aget arr2 i))))
            (recur (inc i))))
        
        result))))

(defn- simd-scalar-op
  "SIMD-optimized scalar operation (e.g., scaling)"
  [^doubles arr scalar f]
  (if-not simd-available
    ;; Fallback to optimized scalar implementation
    (let [len (alength arr)
          ^doubles result (double-array len)
          s (double scalar)]
      (loop [i 0]
        (when (< i len)
          (aset result i (double (f (aget arr i) s)))
          (recur (inc i))))
      result)
    
    ;; Vector API implementation
    (let [len (alength arr)
          ^doubles result (double-array len)
          species (DoubleVector/SPECIES_PREFERRED)
          loop-bound (.loopBound species len)
          scalar-vec (.broadcast species (double scalar))]
      
      ;; Process vector-sized chunks
      (loop [i 0]
        (when (< i loop-bound)
          (let [vector (.fromArray species arr i)
                processed (case f
                            +    (.add vector scalar-vec)
                            -    (.sub vector scalar-vec)
                            *    (.mul vector scalar-vec)
                            /    (.div vector scalar-vec)
                            ;; For custom functions, fall back to scalar
                            (throw (UnsupportedOperationException. 
                                   "Custom functions not yet supported in SIMD")))]
            (.intoArray processed result i)
            (recur (+ i (.length species))))))
      
      ;; Process remaining elements
      (loop [i loop-bound]
        (when (< i len)
          (aset result i (double (f (aget arr i) (double scalar))))
          (recur (inc i))))
      
      result)))

;; ===================================================================================
;; Parallel Processing for Large Arrays
;; ===================================================================================

(defrecord VectorizedTask [^doubles arr1 ^doubles arr2 f start end result-offset]
  RecursiveTask
  (compute [this]
    (let [size (- end start)]
      (if (< size parallel-threshold)
        ;; Process chunk directly
        (if arr2
          ;; Binary operation
          (let [chunk1 (Arrays/copyOfRange arr1 start end)
                chunk2 (Arrays/copyOfRange arr2 start end)]
            (simd-element-map-binary chunk1 chunk2 f))
          ;; Unary operation
          (let [chunk (Arrays/copyOfRange arr1 start end)]
            (simd-element-map-unary chunk f)))
        
        ;; Split task for parallel processing
        (let [mid (+ start (quot size 2))
              left (VectorizedTask. arr1 arr2 f start mid result-offset)
              right (VectorizedTask. arr1 arr2 f mid end (+ result-offset (- mid start)))]
          (.fork left)
          (let [right-result (.compute right)
                left-result (.join left)]
            ;; Combine results
            (let [total-size (- end start)
                  ^doubles combined (double-array total-size)]
              (System/arraycopy left-result 0 combined 0 (alength left-result))
              (System/arraycopy right-result 0 combined (alength left-result) (alength right-result))
              combined)))))))

(defn- parallel-element-map
  "Parallel processing for very large arrays"
  [^doubles arr1 ^doubles arr2 f]
  (let [pool (ForkJoinPool/commonPool)
        task (VectorizedTask. arr1 arr2 f 0 (alength arr1) 0)]
    (.invoke pool task)))

;; ===================================================================================
;; Public API
;; ===================================================================================

(defn vectorized-element-map
  "High-performance element-wise mapping with automatic SIMD and parallel optimization.
   
   For unary operations: (vectorized-element-map arr f)
   For binary operations: (vectorized-element-map arr1 arr2 f)
   For scalar operations: (vectorized-element-map arr scalar f)
   
   Automatically chooses between:
   - SIMD vectorization (Vector API) for medium arrays
   - Parallel + SIMD processing for large arrays  
   - Optimized scalar loops for small arrays"
  ([^doubles arr f]
   (let [len (alength arr)]
     (cond
       (>= len parallel-threshold)
       (parallel-element-map arr nil f)
       
       (>= len simd-threshold)
       (simd-element-map-unary arr f)
       
       :else
       ;; Small arrays - simple optimized loop
       (let [^doubles result (double-array len)]
         (dotimes [i len]
           (aset result i (double (f (aget arr i)))))
         result))))
  
  ([^doubles arr1 arr2-or-scalar f]
   (if (number? arr2-or-scalar)
     ;; Scalar operation
     (let [len (alength arr1)]
       (cond
         (>= len simd-threshold)
         (simd-scalar-op arr1 arr2-or-scalar f)
         
         :else
         ;; Small arrays - simple optimized loop
         (let [^doubles result (double-array len)
               s (double arr2-or-scalar)]
           (dotimes [i len]
             (aset result i (double (f (aget arr1 i) s))))
           result)))
     
     ;; Binary array operation
     (let [^doubles arr2 arr2-or-scalar
           len (alength arr1)]
       (when-not (== len (alength arr2))
         (error "Arrays must have same length"))
       
       (cond
         (>= len parallel-threshold)
         (parallel-element-map arr1 arr2 f)
         
         (>= len simd-threshold)
         (simd-element-map-binary arr1 arr2 f)
         
         :else
         ;; Small arrays - simple optimized loop
         (let [^doubles result (double-array len)]
           (dotimes [i len]
             (aset result i (double (f (aget arr1 i) (aget arr2 i)))))
           result))))))

(defn vectorized-scale
  "High-performance scalar multiplication using SIMD when available"
  [^doubles arr scalar]
  (vectorized-element-map arr scalar *))

(defn vectorized-add
  "High-performance element-wise addition using SIMD when available"
  [^doubles arr1 ^doubles arr2]
  (vectorized-element-map arr1 arr2 +))

(defn vectorized-multiply
  "High-performance element-wise multiplication using SIMD when available"
  [^doubles arr1 ^doubles arr2]
  (vectorized-element-map arr1 arr2 *))

;; ===================================================================================
;; Math Function Shortcuts
;; ===================================================================================

(defn vectorized-abs
  "Vectorized absolute value"
  [^doubles arr]
  (vectorized-element-map arr #(Math/abs ^double %)))

(defn vectorized-sqrt
  "Vectorized square root"  
  [^doubles arr]
  (vectorized-element-map arr #(Math/sqrt ^double %)))

(defn vectorized-sin
  "Vectorized sine"
  [^doubles arr]
  (vectorized-element-map arr #(Math/sin ^double %)))

(defn vectorized-cos
  "Vectorized cosine"
  [^doubles arr]
  (vectorized-element-map arr #(Math/cos ^double %)))

(defn vectorized-exp
  "Vectorized exponential"
  [^doubles arr]
  (vectorized-element-map arr #(Math/exp ^double %)))

(defn vectorized-log
  "Vectorized natural logarithm"
  [^doubles arr]
  (vectorized-element-map arr #(Math/log ^double %)))

;; ===================================================================================
;; Performance Utilities
;; ===================================================================================

(defn simd-info
  "Returns information about SIMD capabilities"
  []
  {:simd-available simd-available
   :vector-api-available (vector-api-available?)
   :preferred-species-length (when simd-available
                               (try 
                                 (.length (DoubleVector/SPECIES_PREFERRED))
                                 (catch Exception _ "unknown")))
   :simd-threshold simd-threshold
   :parallel-threshold parallel-threshold
   :processor-count (.availableProcessors (Runtime/getRuntime))})