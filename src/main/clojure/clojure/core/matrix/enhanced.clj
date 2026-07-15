(ns clojure.core.matrix.enhanced
  "Enhanced core.matrix with integrated performance and usability improvements.
   
   This namespace provides a unified interface to all the performance and
   usability enhancements:
   - SIMD vectorization
   - Zero-copy views and stride-aware operations  
   - Adaptive implementation selection
   - Type-safe operations with shape checking
   - Fast dispatch optimization
   
   Use this as a drop-in replacement for core.matrix with significant
   performance improvements and enhanced developer experience."
  (:require [clojure.core.matrix :as m]
            [clojure.core.matrix.protocols :as mp]
            [clojure.core.matrix.impl.simd :as simd]
            [clojure.core.matrix.impl.views :as views]
            [clojure.core.matrix.impl.adaptive :as adaptive]
            [clojure.core.matrix.impl.typed :as typed]
            [clojure.core.matrix.impl.fast-dispatch :as fast]))

;; ===================================================================================
;; Enhanced API - Performance-First Operations
;; ===================================================================================

(defn matrix
  "Create an enhanced matrix with automatic optimization selection"
  [data]
  (adaptive/adaptive-dispatch :construct-matrix [data]))

(defn vector
  "Create an enhanced vector with fast dispatch capabilities"
  [data]
  (if (and (sequential? data) (every? number? data))
    (fast/fast-double-array data)
    (m/matrix data)))

(defn matrix-2d
  "Create an enhanced 2D matrix with fast dispatch"
  [data]
  (if (and (sequential? data) 
           (sequential? (first data))
           (every? #(every? number? %) data))
    (fast/fast-2d-double-array data)
    (m/matrix data)))

;; ===================================================================================
;; High-Performance Operations
;; ===================================================================================

(defn multiply
  "Enhanced matrix multiplication with adaptive optimization"
  [a b]
  (adaptive/adaptive-matrix-multiply a b))

(defn dot
  "Enhanced dot product with fast dispatch"
  [a b]
  (fast/fast-dot a b))

(defn add
  "Enhanced matrix addition with shape validation"
  [a b]
  (typed/typed-add a b))

(defn subtract
  "Enhanced matrix subtraction with shape validation"
  [a b]
  (typed/typed-subtract a b))

(defn element-multiply
  "Enhanced element-wise multiplication"
  [a b]
  (typed/typed-element-multiply a b))

(defn scale
  "Enhanced scalar multiplication with type preservation"
  [matrix scalar]
  (typed/typed-scale matrix scalar))

;; ===================================================================================
;; SIMD-Accelerated Operations
;; ===================================================================================

(defn abs
  "SIMD-accelerated absolute value"
  [matrix]
  (if (and (mp/is-vector? matrix) (>= (mp/element-count matrix) 64))
    (simd/vectorized-abs (mp/to-double-array matrix))
    (m/abs matrix)))

(defn sqrt
  "SIMD-accelerated square root"
  [matrix]
  (if (and (mp/is-vector? matrix) (>= (mp/element-count matrix) 64))
    (simd/vectorized-sqrt (mp/to-double-array matrix))
    (m/sqrt matrix)))

(defn sin
  "SIMD-accelerated sine"
  [matrix]
  (if (and (mp/is-vector? matrix) (>= (mp/element-count matrix) 64))
    (simd/vectorized-sin (mp/to-double-array matrix))
    (m/sin matrix)))

(defn cos
  "SIMD-accelerated cosine"
  [matrix]
  (if (and (mp/is-vector? matrix) (>= (mp/element-count matrix) 64))
    (simd/vectorized-cos (mp/to-double-array matrix))
    (m/cos matrix)))

(defn exp
  "SIMD-accelerated exponential"
  [matrix]
  (if (and (mp/is-vector? matrix) (>= (mp/element-count matrix) 64))
    (simd/vectorized-exp (mp/to-double-array matrix))
    (m/exp matrix)))

(defn log
  "SIMD-accelerated natural logarithm"
  [matrix]
  (if (and (mp/is-vector? matrix) (>= (mp/element-count matrix) 64))
    (simd/vectorized-log (mp/to-double-array matrix))
    (m/log matrix)))

;; ===================================================================================
;; Zero-Copy View Operations
;; ===================================================================================

(defn submatrix
  "Create a zero-copy submatrix view when possible"
  [matrix & args]
  (if (>= (mp/element-count matrix) 1024)
    (apply views/subview (views/array-view matrix) args)
    (apply m/submatrix matrix args)))

(defn slice
  "Create a zero-copy slice view"
  [matrix start end]
  (adaptive/adaptive-slice matrix start end))

(defn transpose
  "Enhanced transpose with view optimization"
  [matrix]
  (if (>= (mp/element-count matrix) 1024)
    (views/transpose-view (views/array-view matrix))
    (typed/typed-transpose matrix)))

(defn reshape
  "Enhanced reshape with zero-copy optimization"
  [matrix new-shape]
  (if (>= (mp/element-count matrix) 1024)
    (views/reshape-view (views/array-view matrix) new-shape)
    (m/reshape matrix new-shape)))

;; ===================================================================================
;; Type-Safe Operations
;; ===================================================================================

(defn typed-matrix
  "Create a matrix with compile-time shape checking"
  [rows cols data]
  (typed/typed-matrix rows cols data))

(defn typed-vector
  "Create a vector with compile-time length checking"
  [length data]
  (typed/typed-vector length data))

(defn zeros
  "Create a typed zero matrix"
  [& shape]
  (apply typed/typed-zeros shape))

(defn ones
  "Create a typed ones matrix"
  [& shape]
  (apply typed/typed-ones shape))

(defn identity-matrix
  "Create a typed identity matrix"
  [size]
  (typed/typed-identity size))

(defn random-matrix
  "Create a typed random matrix"
  [& shape]
  (apply typed/typed-random shape))

;; ===================================================================================
;; Performance Monitoring and Configuration
;; ===================================================================================

(defn performance-info
  "Get comprehensive performance information"
  []
  {:simd (simd/simd-info)
   :adaptive (adaptive/adaptive-info)
   :fast-dispatch (fast/dispatch-info)
   :recommendations (performance-recommendations)})

(defn- performance-recommendations
  "Provide performance recommendations based on system capabilities"
  []
  (let [simd-info (simd/simd-info)
        hw-info (:hardware (adaptive/adaptive-info))]
    (cond-> []
      (not (:simd-available simd-info))
      (conj "Consider upgrading to JDK 16+ for SIMD acceleration")
      
      (< (:processor-count hw-info) 4)
      (conj "Limited CPU cores - parallel operations may not provide benefit")
      
      (< (:available-memory hw-info) (* 1024 1024 1024))
      (conj "Limited memory - consider using views for large matrices")
      
      true
      (conj "Use enhanced.* functions for optimal performance"))))

(defn benchmark
  "Benchmark enhanced operations vs standard core.matrix"
  [operation size iterations]
  (let [test-data (case operation
                    :matrix-multiply [(random-matrix size size) (random-matrix size size)]
                    :dot [(random-matrix size) (random-matrix size)]
                    :element-map [(random-matrix size) abs]
                    [(random-matrix size)])
        
        ;; Benchmark enhanced operation
        start-enhanced (System/nanoTime)
        _ (dotimes [_ iterations]
            (case operation
              :matrix-multiply (apply multiply test-data)
              :dot (apply dot test-data)
              :element-map (apply simd/vectorized-element-map test-data)
              (first test-data)))
        enhanced-time (- (System/nanoTime) start-enhanced)
        
        ;; Benchmark standard operation
        start-standard (System/nanoTime)
        _ (dotimes [_ iterations]
            (case operation
              :matrix-multiply (apply m/mmul test-data)
              :dot (apply m/dot test-data)
              :element-map (m/emap (second test-data) (first test-data))
              (first test-data)))
        standard-time (- (System/nanoTime) start-standard)]
    
    {:enhanced-time-ns enhanced-time
     :standard-time-ns standard-time
     :speedup (/ (double standard-time) enhanced-time)
     :enhanced-ops-per-sec (/ (* iterations 1e9) enhanced-time)
     :standard-ops-per-sec (/ (* iterations 1e9) standard-time)
     :operation operation
     :size size}))

(defn configure!
  "Configure enhanced matrix system"
  [& {:keys [enable-simd enable-views enable-adaptive enable-typing]
      :or {enable-simd true enable-views true enable-adaptive true enable-typing true}}]
  (adaptive/configure-adaptive! 
    {:enable-simd enable-simd
     :enable-views enable-views
     :enable-parallel true
     :performance-learning enable-adaptive})
  
  (when enable-typing
    (typed/enable-shape-checking!))
  
  {:simd-enabled enable-simd
   :views-enabled enable-views
   :adaptive-enabled enable-adaptive
   :typing-enabled enable-typing})

;; ===================================================================================
;; Fluent API for Chaining Operations
;; ===================================================================================

(defprotocol EnhancedMatrix
  "Enhanced matrix protocol for fluent operations"
  (->matrix [this] "Convert to enhanced matrix")
  (chain-multiply [this other] "Chainable matrix multiplication")
  (chain-add [this other] "Chainable addition")
  (chain-scale [this factor] "Chainable scaling")
  (chain-transpose [this] "Chainable transpose")
  (chain-abs [this] "Chainable absolute value")
  (materialize [this] "Convert views to concrete arrays"))

(deftype EnhancedMatrixWrapper [data]
  EnhancedMatrix
  (->matrix [_] data)
  (chain-multiply [_ other] 
    (EnhancedMatrixWrapper. (multiply data (->matrix other))))
  (chain-add [_ other] 
    (EnhancedMatrixWrapper. (add data (->matrix other))))
  (chain-scale [_ factor] 
    (EnhancedMatrixWrapper. (scale data factor)))
  (chain-transpose [_] 
    (EnhancedMatrixWrapper. (transpose data)))
  (chain-abs [_] 
    (EnhancedMatrixWrapper. (abs data)))
  (materialize [_] 
    (if (views/array-view? data)
      (views/materialize-view data)
      data)))

(defn ->
  "Start a fluent operation chain"
  [matrix]
  (EnhancedMatrixWrapper. matrix))

(defn *
  "Fluent matrix multiplication"
  [wrapped other]
  (chain-multiply wrapped other))

(defn +
  "Fluent matrix addition"
  [wrapped other]
  (chain-add wrapped other))

(defn scale-by
  "Fluent scaling"
  [wrapped factor]
  (chain-scale wrapped factor))

(defn T
  "Fluent transpose"
  [wrapped]
  (chain-transpose wrapped))

(defn abs-val
  "Fluent absolute value"
  [wrapped]
  (chain-abs wrapped))

;; ===================================================================================
;; Interactive Development Helpers
;; ===================================================================================

(defn visualize
  "ASCII visualization of small matrices"
  ([matrix] (visualize matrix {}))
  ([matrix {:keys [precision width] :or {precision 3 width 8}}]
   (let [shape (mp/get-shape matrix)]
     (case (count shape)
       1 (let [data (mp/to-vector matrix)]
           (println (str "[" (clojure.string/join " " 
                               (map #(format (str "%" width "." precision "f") %) data)) "]")))
       2 (let [[rows cols] shape]
           (dotimes [i rows]
             (print "[")
             (dotimes [j cols]
               (print (format (str "%" width "." precision "f") (mp/get-2d matrix i j)))
               (when (< j (dec cols)) (print " ")))
             (println "]")))
       (println "Visualization not supported for" (count shape) "D matrices")))))

(defn describe
  "Comprehensive matrix description"
  [matrix]
  (merge
    (typed/describe-matrix matrix)
    {:enhanced? true
     :simd-compatible? (and (mp/is-vector? matrix) 
                           (>= (mp/element-count matrix) (:simd-threshold (simd/simd-info))))
     :view-efficient? (>= (mp/element-count matrix) 1024)
     :fast-dispatch? (or (instance? fast/IFastMatrix matrix)
                        (instance? fast/IFastVector matrix))}))

(defn profile
  "Profile a matrix operation"
  [operation-name operation-fn]
  (let [start-time (System/nanoTime)
        result (operation-fn)
        end-time (System/nanoTime)
        elapsed (- end-time start-time)]
    (println (format "%s completed in %.2f ms" 
                     operation-name (/ elapsed 1e6)))
    result))

;; ===================================================================================
;; Examples and Documentation
;; ===================================================================================

(comment
  ;; Example usage of enhanced core.matrix
  
  ;; Create matrices with automatic optimization
  (def A (matrix-2d [[1 2 3] [4 5 6] [7 8 9]]))
  (def B (matrix-2d [[9 8 7] [6 5 4] [3 2 1]]))
  (def v (vector [1 2 3 4 5]))
  
  ;; High-performance operations
  (def C (multiply A B))           ; Adaptive matrix multiplication
  (def d (dot v v))               ; Fast dispatch dot product
  (def E (add A B))               ; Type-safe addition
  
  ;; SIMD-accelerated operations
  (def large-vec (vector (range 1000)))
  (def abs-vec (abs large-vec))   ; SIMD absolute value
  (def sqrt-vec (sqrt large-vec)) ; SIMD square root
  
  ;; Zero-copy views
  (def sub-A (submatrix A [0 2] [0 2]))  ; Zero-copy submatrix
  (def transposed (transpose A))          ; Zero-copy transpose (for large matrices)
  
  ;; Type-safe operations
  (def typed-A (typed-matrix 3 3 [[1 2 3] [4 5 6] [7 8 9]]))
  (def typed-result (typed/typed-multiply typed-A typed-A))
  
  ;; Fluent API
  (-> A
      (chain-multiply B)
      (chain-add A)
      (chain-scale 2.0)
      (chain-transpose)
      (materialize))
  
  ;; Performance monitoring
  (performance-info)
  (benchmark :matrix-multiply 100 1000)
  (configure! :enable-simd true :enable-views true)
  
  ;; Interactive development
  (visualize A)
  (describe A)
  (profile "Matrix multiplication" #(multiply A B)))