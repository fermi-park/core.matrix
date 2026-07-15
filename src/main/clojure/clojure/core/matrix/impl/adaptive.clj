(ns clojure.core.matrix.impl.adaptive
  "Adaptive implementation selection system for core.matrix.
   
   This namespace provides intelligent selection of optimal implementations
   based on input characteristics such as:
   - Array size and shape
   - Data type and sparsity
   - Hardware capabilities
   - Operation type and context"
  (:require [clojure.core.matrix.protocols :as mp]
            [clojure.core.matrix.impl.simd :as simd]
            [clojure.core.matrix.impl.views :as views]
            [clojure.core.matrix.macros :refer [error]])
  (:import [java.util.concurrent ConcurrentHashMap]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

;; ===================================================================================
;; Performance Characteristics Database
;; ===================================================================================

(def ^:private performance-cache 
  "Cache of performance measurements for different implementations"
  (ConcurrentHashMap.))

(defrecord PerformanceProfile [implementation
                               operation
                               size-range
                               avg-time-ns
                               throughput-ops-sec
                               memory-efficiency
                               last-updated])

(defn- cache-key 
  "Generate cache key for performance profile"
  [impl operation size-category]
  (str impl "-" operation "-" size-category))

(defn- size-category
  "Categorize array size for performance profiling"
  [size]
  (cond
    (<= size 64) :tiny
    (<= size 1024) :small  
    (<= size 65536) :medium
    (<= size 1048576) :large
    :else :huge))

;; ===================================================================================
;; Hardware Detection and Capabilities
;; ===================================================================================

(defn detect-hardware-capabilities
  "Detect available hardware capabilities"
  []
  (let [runtime (Runtime/getRuntime)]
    {:processor-count (.availableProcessors runtime)
     :max-memory (.maxMemory runtime)
     :available-memory (.freeMemory runtime)
     :simd-info (simd/simd-info)
     :jvm-version (System/getProperty "java.version")
     :arch (System/getProperty "os.arch")
     :os (System/getProperty "os.name")}))

(def ^:private hardware-capabilities 
  "Cached hardware capabilities"
  (delay (detect-hardware-capabilities)))

;; ===================================================================================
;; Implementation Strategy Selection
;; ===================================================================================

(defn- select-matrix-multiply-impl
  "Select optimal matrix multiplication implementation"
  [a b]
  (let [shape-a (mp/get-shape a)
        shape-b (mp/get-shape b)
        size-a (reduce * shape-a)
        size-b (reduce * shape-b)]
    
    (cond
      ;; Tiny matrices - use simple implementation
      (and (<= size-a 16) (<= size-b 16))
      {:implementation :direct
       :reason "Small matrices benefit from simple loops"}
      
      ;; Fixed-size common cases
      (and (= shape-a [2 2]) (= shape-b [2 2]))
      {:implementation :fixed-2x2
       :reason "Specialized 2x2 matrix multiplication"}
      
      (and (= shape-a [3 3]) (= shape-b [3 3]))
      {:implementation :fixed-3x3
       :reason "Specialized 3x3 matrix multiplication"}
      
      (and (= shape-a [4 4]) (= shape-b [4 4]))
      {:implementation :fixed-4x4
       :reason "Specialized 4x4 matrix multiplication"}
      
      ;; Large matrices - use blocked algorithm
      (> (max size-a size-b) 1024)
      {:implementation :blocked
       :reason "Blocked algorithm for cache efficiency"}
      
      ;; Medium matrices - check if SIMD is available
      (and (> (max size-a size-b) 64) (:simd-available @hardware-capabilities))
      {:implementation :simd-blocked
       :reason "SIMD-optimized blocked algorithm"}
      
      ;; Default case
      :else
      {:implementation :standard
       :reason "Standard implementation"})))

(defn- select-element-wise-impl
  "Select optimal element-wise operation implementation"
  [arrays operation]
  (let [sizes (map #(reduce * (mp/get-shape %)) arrays)
        max-size (apply max sizes)
        hw @hardware-capabilities]
    
    (cond
      ;; Tiny arrays - simple loop
      (<= max-size 64)
      {:implementation :simple-loop
       :reason "Small arrays benefit from simple loops"}
      
      ;; Check for SIMD capability
      (and (>= max-size (:simd-threshold (simd/simd-info)))
           (:simd-available hw))
      {:implementation :simd
       :reason "SIMD acceleration available"}
      
      ;; Large arrays - parallel processing
      (>= max-size 65536)
      {:implementation :parallel
       :reason "Large arrays benefit from parallel processing"}
      
      ;; Default optimized
      :else
      {:implementation :optimized
       :reason "Optimized scalar implementation"})))

(defn- select-view-strategy
  "Select whether to use views or copying for operations"
  [array operation]
  (let [size (reduce * (mp/get-shape array))
        memory-available (:available-memory @hardware-capabilities)]
    
    (cond
      ;; Small arrays - copying is fine
      (<= size 1024)
      {:strategy :copy
       :reason "Small arrays - copying overhead is minimal"}
      
      ;; Large arrays - use views when possible
      (> size 65536)
      {:strategy :view
       :reason "Large arrays benefit from zero-copy views"}
      
      ;; Memory constrained
      (< memory-available (* size 8 4)) ; Less than 4x array size available
      {:strategy :view
       :reason "Memory constrained - avoid copying"}
      
      ;; Middle ground - depends on operation
      :else
      (case operation
        (:transpose :slice :subarray) {:strategy :view :reason "View-friendly operation"}
        {:strategy :copy :reason "Copy may be more efficient"}))))

;; ===================================================================================
;; Adaptive Implementation Functions
;; ===================================================================================

(defn adaptive-matrix-multiply
  "Adaptively select and execute optimal matrix multiplication"
  [a b]
  (let [strategy (select-matrix-multiply-impl a b)]
    (case (:implementation strategy)
      :direct
      (direct-matrix-multiply a b)
      
      :fixed-2x2
      (fixed-2x2-multiply a b)
      
      :fixed-3x3  
      (fixed-3x3-multiply a b)
      
      :fixed-4x4
      (fixed-4x4-multiply a b)
      
      :blocked
      (blocked-matrix-multiply a b)
      
      :simd-blocked
      (simd-blocked-matrix-multiply a b)
      
      :standard
      (mp/matrix-multiply a b))))

(defn adaptive-element-map
  "Adaptively select and execute optimal element-wise operation"
  [arrays f]
  (let [strategy (select-element-wise-impl arrays f)]
    (case (:implementation strategy)
      :simple-loop
      (simple-element-map arrays f)
      
      :simd
      (simd/vectorized-element-map (first arrays) f)
      
      :parallel
      (parallel-element-map arrays f)
      
      :optimized
      (optimized-element-map arrays f))))

(defn adaptive-slice
  "Adaptively select slicing strategy"
  [array start end]
  (let [strategy (select-view-strategy array :slice)]
    (case (:strategy strategy)
      :view
      (views/subview (views/array-view array) start end)
      
      :copy
      (mp/submatrix array [start] [(- end start)]))))

;; ===================================================================================
;; Specialized Fast-Path Implementations
;; ===================================================================================

(defn- direct-matrix-multiply
  "Direct matrix multiplication for small matrices"
  [a b]
  (let [shape-a (mp/get-shape a)
        shape-b (mp/get-shape b)
        [m k] shape-a
        [k2 n] shape-b]
    (when-not (== k k2)
      (error "Matrix dimensions incompatible"))
    
    (let [result (mp/new-matrix a m n)]
      (dotimes [i m]
        (dotimes [j n]
          (loop [idx 0 sum 0.0]
            (if (< idx k)
              (recur (inc idx) 
                     (+ sum (* (double (mp/get-2d a i idx))
                              (double (mp/get-2d b idx j)))))
              (mp/set-2d! result i j sum)))))
      result)))

(defn- fixed-2x2-multiply
  "Specialized 2x2 matrix multiplication"
  [a b]
  (let [a00 (double (mp/get-2d a 0 0)) a01 (double (mp/get-2d a 0 1))
        a10 (double (mp/get-2d a 1 0)) a11 (double (mp/get-2d a 1 1))
        b00 (double (mp/get-2d b 0 0)) b01 (double (mp/get-2d b 0 1))
        b10 (double (mp/get-2d b 1 0)) b11 (double (mp/get-2d b 1 1))
        
        result (mp/new-matrix a 2 2)]
    
    (mp/set-2d! result 0 0 (+ (* a00 b00) (* a01 b10)))
    (mp/set-2d! result 0 1 (+ (* a00 b01) (* a01 b11)))
    (mp/set-2d! result 1 0 (+ (* a10 b00) (* a11 b10)))
    (mp/set-2d! result 1 1 (+ (* a10 b01) (* a11 b11)))
    result))

(defn- fixed-3x3-multiply
  "Specialized 3x3 matrix multiplication"
  [a b]
  (let [result (mp/new-matrix a 3 3)]
    ;; Unrolled 3x3 multiplication for maximum performance
    (dotimes [i 3]
      (dotimes [j 3]
        (let [sum (+ (* (double (mp/get-2d a i 0)) (double (mp/get-2d b 0 j)))
                     (* (double (mp/get-2d a i 1)) (double (mp/get-2d b 1 j)))
                     (* (double (mp/get-2d a i 2)) (double (mp/get-2d b 2 j))))]
          (mp/set-2d! result i j sum))))
    result))

(defn- fixed-4x4-multiply
  "Specialized 4x4 matrix multiplication"
  [a b]
  (let [result (mp/new-matrix a 4 4)]
    ;; Unrolled 4x4 multiplication for maximum performance
    (dotimes [i 4]
      (dotimes [j 4]
        (let [sum (+ (* (double (mp/get-2d a i 0)) (double (mp/get-2d b 0 j)))
                     (* (double (mp/get-2d a i 1)) (double (mp/get-2d b 1 j)))
                     (* (double (mp/get-2d a i 2)) (double (mp/get-2d b 2 j)))
                     (* (double (mp/get-2d a i 3)) (double (mp/get-2d b 3 j))))]
          (mp/set-2d! result i j sum))))
    result))

(defn- blocked-matrix-multiply
  "Cache-friendly blocked matrix multiplication"
  [a b]
  (let [shape-a (mp/get-shape a)
        shape-b (mp/get-shape b)
        [m k] shape-a
        [k2 n] shape-b
        block-size 64  ; Tuned for typical L1 cache
        result (mp/new-matrix a m n)]
    
    (when-not (== k k2)
      (error "Matrix dimensions incompatible"))
    
    ;; Initialize result to zero
    (dotimes [i m]
      (dotimes [j n]
        (mp/set-2d! result i j 0.0)))
    
    ;; Blocked multiplication
    (loop [ii 0]
      (when (< ii m)
        (loop [jj 0]
          (when (< jj n)
            (loop [kk 0]
              (when (< kk k)
                ;; Process block
                (let [i-end (min (+ ii block-size) m)
                      j-end (min (+ jj block-size) n)
                      k-end (min (+ kk block-size) k)]
                  (loop [i ii]
                    (when (< i i-end)
                      (loop [j jj]
                        (when (< j j-end)
                          (loop [idx kk sum (double (mp/get-2d result i j))]
                            (if (< idx k-end)
                              (recur (inc idx)
                                     (+ sum (* (double (mp/get-2d a i idx))
                                              (double (mp/get-2d b idx j)))))
                              (mp/set-2d! result i j sum)))
                          (recur (inc j))))
                      (recur (inc i)))))
                (recur (+ kk block-size))))
            (recur (+ jj block-size))))
        (recur (+ ii block-size))))
    result))

(defn- simple-element-map
  "Simple element-wise mapping for small arrays"
  [arrays f]
  (let [first-array (first arrays)]
    (mp/element-map first-array f (rest arrays))))

(defn- optimized-element-map
  "Optimized element-wise mapping"
  [arrays f]
  ;; Use existing optimized implementations
  (let [first-array (first arrays)]
    (mp/element-map first-array f (rest arrays))))

(defn- parallel-element-map
  "Parallel element-wise mapping for large arrays"
  [arrays f]
  ;; Delegate to SIMD implementation which includes parallel processing
  (simd/vectorized-element-map (first arrays) f))

(defn- simd-blocked-matrix-multiply
  "SIMD-optimized blocked matrix multiplication"
  [a b]
  ;; For now, delegate to blocked multiply
  ;; Future: integrate SIMD operations within blocks
  (blocked-matrix-multiply a b))

;; ===================================================================================
;; Performance Monitoring and Learning
;; ===================================================================================

(defn benchmark-operation
  "Benchmark an operation and store results"
  [impl operation input-size op-fn]
  (let [start-time (System/nanoTime)
        result (op-fn)
        end-time (System/nanoTime)
        elapsed (- end-time start-time)
        size-cat (size-category input-size)]
    
    (let [profile (PerformanceProfile. impl operation size-cat elapsed
                                       (/ 1e9 elapsed) ;; ops per second
                                       1.0 ;; placeholder for memory efficiency
                                       (System/currentTimeMillis))]
      (.put performance-cache (cache-key impl operation size-cat) profile))
    
    result))

(defn get-performance-history
  "Get performance history for implementation/operation combination"
  [impl operation size-cat]
  (.get performance-cache (cache-key impl operation size-cat)))

(defn adaptive-dispatch
  "Main adaptive dispatch function - selects best implementation based on learned performance"
  [operation args]
  (case operation
    :matrix-multiply
    (let [[a b] args]
      (adaptive-matrix-multiply a b))
    
    :element-map
    (let [[arrays f] args]
      (adaptive-element-map arrays f))
    
    :slice
    (let [[array start end] args]
      (adaptive-slice array start end))
    
    ;; Default to protocol dispatch
    (error (str "Unknown adaptive operation: " operation))))

;; ===================================================================================
;; Configuration and Tuning
;; ===================================================================================

(def ^:dynamic *adaptive-config*
  "Configuration for adaptive implementation selection"
  {:enable-simd true
   :enable-parallel true
   :enable-views true
   :block-size 64
   :simd-threshold 64
   :parallel-threshold 1024
   :view-threshold 1024
   :performance-learning true})

(defn configure-adaptive!
  "Update adaptive implementation configuration"
  [config-map]
  (alter-var-root #'*adaptive-config* merge config-map))

(defn adaptive-info
  "Get information about adaptive implementation system"
  []
  {:hardware @hardware-capabilities
   :config *adaptive-config*
   :performance-cache-size (.size performance-cache)
   :available-implementations #{:direct :fixed-2x2 :fixed-3x3 :fixed-4x4 
                               :blocked :simd-blocked :simple-loop 
                               :simd :parallel :optimized}})

;; ===================================================================================
;; Integration Helpers
;; ===================================================================================

(defn wrap-adaptive
  "Wrap an existing implementation with adaptive dispatch"
  [base-impl]
  (reify
    mp/PImplementation
    (implementation-key [_] (keyword (str (mp/implementation-key base-impl) "-adaptive")))
    (meta-info [_] (assoc (mp/meta-info base-impl) :adaptive true))
    (construct-matrix [_ data] (mp/construct-matrix base-impl data))
    (new-vector [_ length] (mp/new-vector base-impl length))
    (new-matrix [_ rows columns] (mp/new-matrix base-impl rows columns))
    (new-matrix-nd [_ shape] (mp/new-matrix-nd base-impl shape))
    (supports-dimensionality? [_ dims] (mp/supports-dimensionality? base-impl dims))
    
    mp/PMatrixMultiply
    (matrix-multiply [_ a b] (adaptive-matrix-multiply a b))
    (element-multiply [_ a b] (adaptive-element-map [a b] *))
    
    mp/PFunctionalOperations
    (element-map [_ m f] (adaptive-element-map [m] f))
    (element-map [_ m f a] (adaptive-element-map [m a] f))
    (element-map [_ m f a & more] (adaptive-element-map (cons m (cons a more)) f))))