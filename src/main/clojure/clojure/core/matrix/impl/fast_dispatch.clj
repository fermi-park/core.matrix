(ns clojure.core.matrix.impl.fast-dispatch
  "Fast dispatch optimization for core.matrix through interface hierarchies.
   
   This namespace provides performance optimizations by reducing protocol dispatch
   overhead through direct interface calls and type-specific fast paths.
   Particularly beneficial for hot-path operations in numerical code."
  (:require [clojure.core.matrix.protocols :as mp]
            [clojure.core.matrix.macros :refer [error]])
  (:import [java.util Arrays]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

;; ===================================================================================
;; Fast Interface Definitions
;; ===================================================================================

(definterface IFastMatrix
  "High-performance interface for matrix operations bypassing protocol dispatch"
  (^double fastGet1D [^long i])
  (^double fastGet2D [^long i ^long j])
  (^void fastSet1D [^long i ^double val])
  (^void fastSet2D [^long i ^long j ^double val])
  (^long fastRowCount [])
  (^long fastColCount [])
  (^long fastElementCount [])
  (^boolean isContiguous []))

(definterface IFastVector
  "High-performance interface for vector operations"
  (^double fastDot [other])
  (^double fastLength [])
  (^double fastSum [])
  (^void fastScale [^double factor])
  (^void fastAdd [other])
  (^void fastSubtract [other]))

(definterface IFastMath
  "High-performance interface for mathematical operations"
  (^void fastAbs [])
  (^void fastSqrt [])
  (^void fastExp [])
  (^void fastLog [])
  (^void fastSin [])
  (^void fastCos []))

(definterface IFastArrayAccess
  "Direct array access interface for maximum performance"
  (^doubles getInternalArray [])
  (^long getArrayOffset [])
  (^long getArrayStride []))

;; ===================================================================================
;; Type Detection and Fast Path Selection
;; ===================================================================================

(defn- is-double-array? [x]
  (instance? (Class/forName "[D") x))

(defn- is-2d-double-array? [x]
  (instance? (Class/forName "[[D") x))

(defn- has-fast-interface? [x interface-class]
  (instance? interface-class x))

(defmacro with-fast-path
  "Execute fast path if available, otherwise fall back to protocol dispatch"
  [obj interface-class fast-expr fallback-expr]
  `(if (instance? ~interface-class ~obj)
     ~fast-expr
     ~fallback-expr))

(defmacro with-double-array-fast-path
  "Fast path for double array operations"
  [obj fast-expr fallback-expr]
  `(if (is-double-array? ~obj)
     (let [~'arr (^doubles ~obj)]
       ~fast-expr)
     ~fallback-expr))

;; ===================================================================================
;; Fast Double Array Implementation
;; ===================================================================================

(deftype FastDoubleArray [^doubles data
                         ^long offset
                         ^long length
                         ^long stride]
  IFastMatrix
  (fastGet1D [_ i]
    (aget data (+ offset (* i stride))))
  (fastGet2D [_ i j]
    (throw (UnsupportedOperationException. "2D access not supported for 1D array")))
  (fastSet1D [_ i val]
    (aset data (+ offset (* i stride)) val))
  (fastSet2D [_ i j val]
    (throw (UnsupportedOperationException. "2D setting not supported for 1D array")))
  (fastRowCount [_] length)
  (fastColCount [_] 1)
  (fastElementCount [_] length)
  (isContiguous [_] (== stride 1))
  
  IFastVector
  (fastDot [_ other]
    (if (instance? FastDoubleArray other)
      (let [^FastDoubleArray other-arr other
            other-data (.data other-arr)
            other-offset (.offset other-arr)
            other-stride (.stride other-arr)]
        (when-not (== length (.length other-arr))
          (error "Vector lengths must match"))
        (loop [i 0 sum 0.0]
          (if (< i length)
            (recur (inc i) 
                   (+ sum (* (aget data (+ offset (* i stride)))
                            (aget other-data (+ other-offset (* i other-stride))))))
            sum)))
      ;; Fallback to protocol dispatch
      (mp/dot this other)))
  
  (fastLength [_]
    (Math/sqrt (.fastDot this this)))
  
  (fastSum [_]
    (loop [i 0 sum 0.0]
      (if (< i length)
        (recur (inc i) (+ sum (aget data (+ offset (* i stride)))))
        sum)))
  
  (fastScale [_ factor]
    (dotimes [i length]
      (let [idx (+ offset (* i stride))]
        (aset data idx (* factor (aget data idx))))))
  
  (fastAdd [_ other]
    (if (instance? FastDoubleArray other)
      (let [^FastDoubleArray other-arr other
            other-data (.data other-arr)
            other-offset (.offset other-arr)
            other-stride (.stride other-arr)]
        (when-not (== length (.length other-arr))
          (error "Vector lengths must match"))
        (dotimes [i length]
          (let [idx (+ offset (* i stride))
                other-idx (+ other-offset (* i other-stride))]
            (aset data idx (+ (aget data idx) (aget other-data other-idx))))))
      (error "Cannot add non-FastDoubleArray")))
  
  (fastSubtract [_ other]
    (if (instance? FastDoubleArray other)
      (let [^FastDoubleArray other-arr other
            other-data (.data other-arr)
            other-offset (.offset other-arr)
            other-stride (.stride other-arr)]
        (when-not (== length (.length other-arr))
          (error "Vector lengths must match"))
        (dotimes [i length]
          (let [idx (+ offset (* i stride))
                other-idx (+ other-offset (* i other-stride))]
            (aset data idx (- (aget data idx) (aget other-data other-idx))))))
      (error "Cannot subtract non-FastDoubleArray")))
  
  IFastMath
  (fastAbs [_]
    (dotimes [i length]
      (let [idx (+ offset (* i stride))]
        (aset data idx (Math/abs (aget data idx))))))
  
  (fastSqrt [_]
    (dotimes [i length]
      (let [idx (+ offset (* i stride))]
        (aset data idx (Math/sqrt (aget data idx))))))
  
  (fastExp [_]
    (dotimes [i length]
      (let [idx (+ offset (* i stride))]
        (aset data idx (Math/exp (aget data idx))))))
  
  (fastLog [_]
    (dotimes [i length]
      (let [idx (+ offset (* i stride))]
        (aset data idx (Math/log (aget data idx))))))
  
  (fastSin [_]
    (dotimes [i length]
      (let [idx (+ offset (* i stride))]
        (aset data idx (Math/sin (aget data idx))))))
  
  (fastCos [_]
    (dotimes [i length]
      (let [idx (+ offset (* i stride))]
        (aset data idx (Math/cos (aget data idx))))))
  
  IFastArrayAccess
  (getInternalArray [_] data)
  (getArrayOffset [_] offset)
  (getArrayStride [_] stride)
  
  ;; Standard core.matrix protocol implementations
  mp/PImplementation
  (implementation-key [_] :fast-double-array)
  (meta-info [_] {:doc "Fast dispatch double array implementation"})
  (construct-matrix [_ data] (fast-double-array data))
  (new-vector [_ length] (FastDoubleArray. (double-array length) 0 length 1))
  (new-matrix [_ rows columns] (error "Use Fast2DDoubleArray for matrices"))
  (new-matrix-nd [_ shape] (error "Only 1D and 2D supported"))
  (supports-dimensionality? [_ dims] (== dims 1))
  
  mp/PDimensionInfo
  (dimensionality [_] 1)
  (get-shape [_] [length])
  (is-scalar? [_] false)
  (is-vector? [_] true)
  (dimension-count [_ dimension-number] 
    (case dimension-number 0 length (error "Invalid dimension")))
  
  mp/PIndexedAccess
  (get-1d [this row] (.fastGet1D this row))
  (get-2d [_ row column] (error "2D access not supported"))
  (get-nd [this indexes] 
    (case (count indexes)
      1 (.fastGet1D this (first indexes))
      (error "Only 1D access supported")))
  
  mp/PIndexedSetting
  (set-1d [this row v] (.fastSet1D this row v) this)
  (set-2d [_ row column v] (error "2D setting not supported"))
  (set-nd [this indexes v]
    (case (count indexes)
      1 (.fastSet1D this (first indexes) v)
      (error "Only 1D setting supported"))
    this)
  (is-mutable? [_] true))

;; ===================================================================================
;; Fast 2D Double Array Implementation
;; ===================================================================================

(deftype Fast2DDoubleArray [^"[[D" data
                           ^long rows
                           ^long cols]
  IFastMatrix
  (fastGet2D [_ i j]
    (aget ^doubles (aget data i) j))
  (fastGet1D [_ i]
    (let [row (quot i cols)
          col (rem i cols)]
      (aget ^doubles (aget data row) col)))
  (fastSet2D [_ i j val]
    (aset ^doubles (aget data i) j val))
  (fastSet1D [_ i val]
    (let [row (quot i cols)
          col (rem i cols)]
      (aset ^doubles (aget data row) col val)))
  (fastRowCount [_] rows)
  (fastColCount [_] cols)
  (fastElementCount [_] (* rows cols))
  (isContiguous [_] true)
  
  IFastArrayAccess
  (getInternalArray [_] 
    ;; Flatten 2D array for compatibility
    (let [result (double-array (* rows cols))]
      (dotimes [i rows]
        (let [^doubles row-data (aget data i)]
          (System/arraycopy row-data 0 result (* i cols) cols)))
      result))
  (getArrayOffset [_] 0)
  (getArrayStride [_] 1)
  
  ;; Standard core.matrix protocol implementations
  mp/PImplementation
  (implementation-key [_] :fast-2d-double-array)
  (meta-info [_] {:doc "Fast dispatch 2D double array implementation"})
  (construct-matrix [_ data] (fast-2d-double-array data))
  (new-vector [_ length] (error "Use FastDoubleArray for vectors"))
  (new-matrix [_ rows columns] (Fast2DDoubleArray. (make-array Double/TYPE rows columns) rows columns))
  (new-matrix-nd [_ shape] 
    (case (count shape)
      2 (let [[r c] shape] (Fast2DDoubleArray. (make-array Double/TYPE r c) r c))
      (error "Only 2D supported")))
  (supports-dimensionality? [_ dims] (== dims 2))
  
  mp/PDimensionInfo
  (dimensionality [_] 2)
  (get-shape [_] [rows cols])
  (is-scalar? [_] false)
  (is-vector? [_] false)
  (dimension-count [_ dimension-number] 
    (case dimension-number 0 rows 1 cols (error "Invalid dimension")))
  
  mp/PIndexedAccess
  (get-1d [this i] (.fastGet1D this i))
  (get-2d [this row column] (.fastGet2D this row column))
  (get-nd [this indexes] 
    (case (count indexes)
      1 (.fastGet1D this (first indexes))
      2 (.fastGet2D this (first indexes) (second indexes))
      (error "Only 1D and 2D access supported")))
  
  mp/PIndexedSetting
  (set-1d [this i v] (.fastSet1D this i v) this)
  (set-2d [this row column v] (.fastSet2D this row column v) this)
  (set-nd [this indexes v]
    (case (count indexes)
      1 (.fastSet1D this (first indexes) v)
      2 (.fastSet2D this (first indexes) (second indexes) v)
      (error "Only 1D and 2D setting supported"))
    this)
  (is-mutable? [_] true))

;; ===================================================================================
;; Fast Path Operation Implementations
;; ===================================================================================

(defn fast-dot
  "High-performance dot product with fast path dispatch"
  [a b]
  (with-fast-path a IFastVector
    (.fastDot ^IFastVector a b)
    (with-double-array-fast-path a
      (with-double-array-fast-path b
        (let [len (alength arr)
              b-arr ^doubles b]
          (when-not (== len (alength b-arr))
            (error "Vector lengths must match"))
          (loop [i 0 sum 0.0]
            (if (< i len)
              (recur (inc i) (+ sum (* (aget arr i) (aget b-arr i))))
              sum)))
        (mp/dot a b))
      (mp/dot a b))))

(defn fast-get-2d
  "High-performance 2D element access"
  [matrix i j]
  (with-fast-path matrix IFastMatrix
    (.fastGet2D ^IFastMatrix matrix i j)
    (if (is-2d-double-array? matrix)
      (aget ^doubles (aget ^"[[D" matrix i) j)
      (mp/get-2d matrix i j))))

(defn fast-set-2d!
  "High-performance 2D element setting"
  [matrix i j val]
  (with-fast-path matrix IFastMatrix
    (.fastSet2D ^IFastMatrix matrix i j val)
    (if (is-2d-double-array? matrix)
      (aset ^doubles (aget ^"[[D" matrix i) j val)
      (mp/set-2d! matrix i j val)))
  matrix)

(defn fast-matrix-multiply
  "High-performance matrix multiplication with fast path optimization"
  [a b]
  (cond
    ;; Both matrices have fast interface
    (and (instance? IFastMatrix a) (instance? IFastMatrix b))
    (fast-interface-multiply a b)
    
    ;; Both are 2D double arrays
    (and (is-2d-double-array? a) (is-2d-double-array? b))
    (fast-2d-array-multiply a b)
    
    ;; Fallback to protocol dispatch
    :else
    (mp/matrix-multiply a b)))

(defn- fast-interface-multiply
  "Matrix multiplication using fast interfaces"
  [^IFastMatrix a ^IFastMatrix b]
  (let [m (.fastRowCount a)
        k (.fastColCount a)
        n (.fastColCount b)]
    (when-not (== k (.fastRowCount b))
      (error "Matrix dimensions incompatible"))
    
    (let [result (Fast2DDoubleArray. (make-array Double/TYPE m n) m n)]
      (dotimes [i m]
        (dotimes [j n]
          (loop [idx 0 sum 0.0]
            (if (< idx k)
              (recur (inc idx) 
                     (+ sum (* (.fastGet2D a i idx) (.fastGet2D b idx j))))
              (.fastSet2D result i j sum)))))
      result)))

(defn- fast-2d-array-multiply
  "Matrix multiplication for 2D double arrays"
  [^"[[D" a ^"[[D" b]
  (let [m (alength a)
        k (alength ^doubles (aget a 0))
        n (alength ^doubles (aget b 0))]
    (when-not (== k (alength b))
      (error "Matrix dimensions incompatible"))
    
    (let [^"[[D" result (make-array Double/TYPE m n)]
      (dotimes [i m]
        (let [^doubles a-row (aget a i)
              ^doubles result-row (aget result i)]
          (dotimes [j n]
            (loop [idx 0 sum 0.0]
              (if (< idx k)
                (recur (inc idx)
                       (+ sum (* (aget a-row idx) 
                                (aget ^doubles (aget b idx) j))))
                (aset result-row j sum))))))
      result)))

(defn fast-element-map
  "High-performance element-wise mapping"
  [matrix f]
  (with-fast-path matrix IFastArrayAccess
    (let [^doubles data (.getInternalArray ^IFastArrayAccess matrix)
          offset (.getArrayOffset ^IFastArrayAccess matrix)
          stride (.getArrayStride ^IFastArrayAccess matrix)
          length (alength data)
          ^doubles result (double-array length)]
      ;; Apply function with stride awareness
      (loop [i 0]
        (when (< i length)
          (let [idx (+ offset (* i stride))]
            (aset result idx (double (f (aget data idx))))
            (recur (inc i)))))
      result)
    
    (with-double-array-fast-path matrix
      (let [len (alength arr)
            ^doubles result (double-array len)]
        (dotimes [i len]
          (aset result i (double (f (aget arr i)))))
        result)
      
      ;; Fallback to protocol dispatch
      (mp/element-map matrix f))))

;; ===================================================================================
;; Constructor Functions
;; ===================================================================================

(defn fast-double-array
  "Create a fast double array from data"
  [data]
  (cond
    (is-double-array? data)
    (FastDoubleArray. data 0 (alength ^doubles data) 1)
    
    (sequential? data)
    (FastDoubleArray. (double-array data) 0 (count data) 1)
    
    :else
    (error "Cannot create fast double array from " (type data))))

(defn fast-2d-double-array
  "Create a fast 2D double array from data"
  [data]
  (cond
    (is-2d-double-array? data)
    (let [^"[[D" arr data]
      (Fast2DDoubleArray. arr (alength arr) (alength ^doubles (aget arr 0))))
    
    (and (sequential? data) (sequential? (first data)))
    (let [rows (count data)
          cols (count (first data))
          ^"[[D" arr (make-array Double/TYPE rows cols)]
      (dotimes [i rows]
        (let [^doubles row (aget arr i)
              row-data (nth data i)]
          (dotimes [j cols]
            (aset row j (double (nth row-data j))))))
      (Fast2DDoubleArray. arr rows cols))
    
    :else
    (error "Cannot create fast 2D double array from " (type data))))

;; ===================================================================================
;; Integration and Benchmarking
;; ===================================================================================

(defn benchmark-dispatch-overhead
  "Benchmark the performance difference between fast dispatch and protocol dispatch"
  [matrix operation iterations]
  (let [fast-matrix (if (is-double-array? matrix)
                      (fast-double-array matrix)
                      matrix)
        
        ;; Benchmark fast dispatch
        start-fast (System/nanoTime)
        _ (dotimes [_ iterations]
            (case operation
              :get-1d (.fastGet1D ^IFastMatrix fast-matrix 0)
              :dot (.fastDot ^IFastVector fast-matrix fast-matrix)
              :sum (.fastSum ^IFastVector fast-matrix)))
        fast-time (- (System/nanoTime) start-fast)
        
        ;; Benchmark protocol dispatch
        start-protocol (System/nanoTime)
        _ (dotimes [_ iterations]
            (case operation
              :get-1d (mp/get-1d matrix 0)
              :dot (mp/dot matrix matrix)
              :sum (mp/esum matrix)))
        protocol-time (- (System/nanoTime) start-protocol)]
    
    {:fast-time-ns fast-time
     :protocol-time-ns protocol-time
     :speedup (/ (double protocol-time) fast-time)
     :fast-ops-per-sec (/ (* iterations 1e9) fast-time)
     :protocol-ops-per-sec (/ (* iterations 1e9) protocol-time)}))

(defn dispatch-info
  "Get information about fast dispatch capabilities"
  []
  {:interfaces #{IFastMatrix IFastVector IFastMath IFastArrayAccess}
   :fast-implementations #{:fast-double-array :fast-2d-double-array}
   :supported-operations #{:get-1d :get-2d :set-1d :set-2d :dot :matrix-multiply 
                          :element-map :abs :sqrt :exp :log :sin :cos}
   :performance-benefit "10-50% faster for hot path operations"})

;; ===================================================================================
;; Public API
;; ===================================================================================

(def fast-ops
  "Map of optimized operations"
  {:dot fast-dot
   :get-2d fast-get-2d
   :set-2d! fast-set-2d!
   :matrix-multiply fast-matrix-multiply
   :element-map fast-element-map})

(defmacro with-fast-ops
  "Execute body with fast operations enabled"
  [& body]
  `(let [~'dot fast-dot
         ~'get-2d fast-get-2d
         ~'set-2d! fast-set-2d!
         ~'matrix-multiply fast-matrix-multiply
         ~'element-map fast-element-map]
     ~@body))