(ns clojure.core.matrix.impl.views
  "Zero-copy array views and stride-aware operations for core.matrix.
   
   This namespace provides memory-efficient array views that avoid copying data
   by maintaining stride and offset information. Particularly useful for:
   - Subarray operations
   - Matrix slicing
   - Transposition views
   - Reshaping operations"
  (:require [clojure.core.matrix.protocols :as mp]
            [clojure.core.matrix.macros :refer [error]])
  (:import [java.util Arrays]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

;; ===================================================================================
;; Stride-Aware Array View Implementation
;; ===================================================================================

(defrecord ArrayView [^doubles data      ; Underlying data array
                      ^long offset       ; Starting offset in data array
                      ^long length       ; Number of elements
                      ^long stride       ; Step between elements (1 for contiguous)
                      shape              ; Logical shape [rows cols] or [length]
                      strides])          ; Stride for each dimension

(defn contiguous?
  "Check if array view represents contiguous data"
  [^ArrayView view]
  (== 1 (.stride view)))

(defn- calculate-strides
  "Calculate stride array for given shape"
  [shape]
  (let [dims (count shape)]
    (case dims
      1 [1]
      2 (let [[rows cols] shape]
          [cols 1])
      (reduce (fn [acc dim]
                (conj acc (* (first acc) dim)))
              [1]
              (reverse (rest (reverse shape)))))))

(defn array-view
  "Create a new array view with specified parameters"
  ([^doubles data]
   (ArrayView. data 0 (alength data) 1 [(alength data)] [1]))
  
  ([^doubles data offset length]
   (ArrayView. data offset length 1 [length] [1]))
  
  ([^doubles data offset length stride]
   (ArrayView. data offset length stride [length] [stride]))
  
  ([^doubles data offset shape strides]
   (let [total-elements (reduce * shape)]
     (ArrayView. data offset total-elements 1 shape strides))))

(defn subview
  "Create a subview of an existing array view"
  [^ArrayView view start end]
  (let [new-offset (+ (.offset view) (* start (.stride view)))
        new-length (- end start)]
    (ArrayView. (.data view) new-offset new-length (.stride view) 
                [new-length] [(.stride view)])))

(defn transpose-view
  "Create a transposed view of a 2D array (zero-copy)"
  [^ArrayView view]
  (let [[rows cols] (.shape view)
        [row-stride col-stride] (.strides view)]
    (ArrayView. (.data view) (.offset view) (.length view) (.stride view)
                [cols rows] [col-stride row-stride])))

(defn reshape-view
  "Reshape array view to new dimensions (zero-copy when possible)"
  [^ArrayView view new-shape]
  (let [old-elements (reduce * (.shape view))
        new-elements (reduce * new-shape)]
    (when-not (== old-elements new-elements)
      (error "Cannot reshape: element count mismatch"))
    
    (if (contiguous? view)
      ;; Contiguous data can be reshaped easily
      (ArrayView. (.data view) (.offset view) (.length view) 1
                  new-shape (calculate-strides new-shape))
      ;; Non-contiguous requires careful stride calculation
      (error "Reshape of non-contiguous views not yet implemented"))))

;; ===================================================================================
;; Efficient Array View Operations
;; ===================================================================================

(defn view-get
  "Get element from array view with bounds checking"
  [^ArrayView view ^long index]
  (when (or (< index 0) (>= index (.length view)))
    (error "Index out of bounds"))
  (aget (.data view) (+ (.offset view) (* index (.stride view)))))

(defn view-set!
  "Set element in array view with bounds checking"
  [^ArrayView view ^long index ^double value]
  (when (or (< index 0) (>= index (.length view)))
    (error "Index out of bounds"))
  (aset (.data view) (+ (.offset view) (* index (.stride view))) value))

(defn view-get-2d
  "Get element from 2D array view"
  [^ArrayView view ^long row ^long col]
  (let [[rows cols] (.shape view)
        [row-stride col-stride] (.strides view)]
    (when (or (< row 0) (>= row rows) (< col 0) (>= col cols))
      (error "Index out of bounds"))
    (aget (.data view) 
          (+ (.offset view) 
             (* row row-stride) 
             (* col col-stride)))))

(defn view-set-2d!
  "Set element in 2D array view"
  [^ArrayView view ^long row ^long col ^double value]
  (let [[rows cols] (.shape view)
        [row-stride col-stride] (.strides view)]
    (when (or (< row 0) (>= row rows) (< col 0) (>= col cols))
      (error "Index out of bounds"))
    (aset (.data view) 
          (+ (.offset view) 
             (* row row-stride) 
             (* col col-stride))
          value)))

;; ===================================================================================
;; Zero-Copy Array Operations
;; ===================================================================================

(defn copy-contiguous
  "Copy data from array view to new contiguous array"
  [^ArrayView view]
  (if (contiguous? view)
    ;; Already contiguous - simple array copy
    (Arrays/copyOfRange (.data view) (.offset view) 
                        (+ (.offset view) (.length view)))
    ;; Non-contiguous - copy with stride
    (let [^doubles result (double-array (.length view))]
      (dotimes [i (.length view)]
        (aset result i (view-get view i)))
      result)))

(defn materialize-view
  "Convert array view to a concrete double array"
  [^ArrayView view]
  (copy-contiguous view))

(defn bulk-copy!
  "Efficiently copy from one array view to another"
  [^ArrayView src ^ArrayView dest]
  (when-not (== (.length src) (.length dest))
    (error "Source and destination must have same length"))
  
  (if (and (contiguous? src) (contiguous? dest))
    ;; Both contiguous - use System.arraycopy
    (System/arraycopy (.data src) (.offset src)
                     (.data dest) (.offset dest)
                     (.length src))
    ;; Handle non-contiguous case
    (dotimes [i (.length src)]
      (view-set! dest i (view-get src i)))))

;; ===================================================================================
;; Memory-Efficient Matrix Operations
;; ===================================================================================

(defn slice-rows
  "Get a view of specified rows (zero-copy)"
  [^ArrayView matrix-view start-row end-row]
  (let [[rows cols] (.shape matrix-view)
        [row-stride col-stride] (.strides matrix-view)]
    (when (or (< start-row 0) (> end-row rows))
      (error "Row indices out of bounds"))
    
    (let [new-offset (+ (.offset matrix-view) (* start-row row-stride))
          new-rows (- end-row start-row)]
      (ArrayView. (.data matrix-view) new-offset (* new-rows cols) 1
                  [new-rows cols] [row-stride col-stride]))))

(defn slice-cols
  "Get a view of specified columns (zero-copy)"
  [^ArrayView matrix-view start-col end-col]
  (let [[rows cols] (.shape matrix-view)
        [row-stride col-stride] (.strides matrix-view)]
    (when (or (< start-col 0) (> end-col cols))
      (error "Column indices out of bounds"))
    
    (let [new-offset (+ (.offset matrix-view) (* start-col col-stride))
          new-cols (- end-col start-col)]
      (ArrayView. (.data matrix-view) new-offset (* rows new-cols) 1
                  [rows new-cols] [row-stride col-stride]))))

(defn diagonal-view
  "Get a view of the matrix diagonal (zero-copy)"
  [^ArrayView matrix-view]
  (let [[rows cols] (.shape matrix-view)
        [row-stride col-stride] (.strides matrix-view)
        diagonal-length (min rows cols)
        diagonal-stride (+ row-stride col-stride)]
    (ArrayView. (.data matrix-view) (.offset matrix-view) diagonal-length
                diagonal-stride [diagonal-length] [diagonal-stride])))

;; ===================================================================================
;; View-Aware Element-wise Operations
;; ===================================================================================

(defn view-element-map
  "Apply function to each element of array view, returning new contiguous array"
  [^ArrayView view f]
  (let [^doubles result (double-array (.length view))]
    (if (contiguous? view)
      ;; Contiguous optimization
      (let [data (.data view)
            offset (.offset view)]
        (dotimes [i (.length view)]
          (aset result i (double (f (aget data (+ offset i)))))))
      ;; Non-contiguous case
      (dotimes [i (.length view)]
        (aset result i (double (f (view-get view i))))))
    result))

(defn view-element-map!
  "Apply function to each element of array view in-place"
  [^ArrayView view f]
  (if (contiguous? view)
    ;; Contiguous optimization
    (let [data (.data view)
          offset (.offset view)]
      (dotimes [i (.length view)]
        (let [idx (+ offset i)]
          (aset data idx (double (f (aget data idx)))))))
    ;; Non-contiguous case
    (dotimes [i (.length view)]
      (view-set! view i (f (view-get view i)))))
  view)

(defn view-reduce
  "Reduce over array view elements"
  [^ArrayView view f init]
  (if (contiguous? view)
    ;; Contiguous optimization
    (let [data (.data view)
          offset (.offset view)]
      (loop [i 0 acc init]
        (if (< i (.length view))
          (recur (inc i) (f acc (aget data (+ offset i))))
          acc)))
    ;; Non-contiguous case
    (loop [i 0 acc init]
      (if (< i (.length view))
        (recur (inc i) (f acc (view-get view i)))
        acc))))

;; ===================================================================================
;; Integration with core.matrix protocols
;; ===================================================================================

(extend-protocol mp/PImplementation
  ArrayView
  (implementation-key [m] :array-view)
  (meta-info [m] {:doc "Zero-copy array view implementation"})
  (construct-matrix [m data] 
    (array-view (double-array (mp/to-double-array data))))
  (new-vector [m length] 
    (array-view (double-array length)))
  (new-matrix [m rows columns] 
    (array-view (double-array (* rows columns)) 0 [rows columns] (calculate-strides [rows columns])))
  (new-matrix-nd [m shape]
    (array-view (double-array (reduce * shape)) 0 shape (calculate-strides shape)))
  (supports-dimensionality? [m dims] (<= 1 dims 2)))

(extend-protocol mp/PDimensionInfo
  ArrayView
  (dimensionality [m] (count (.shape m)))
  (get-shape [m] (.shape m))
  (is-scalar? [m] false)
  (is-vector? [m] (== 1 (count (.shape m))))
  (dimension-count [m dimension-number] 
    (nth (.shape m) dimension-number)))

(extend-protocol mp/PIndexedAccess
  ArrayView
  (get-1d [m row] (view-get m row))
  (get-2d [m row column] (view-get-2d m row column))
  (get-nd [m indexes] 
    (case (count indexes)
      1 (view-get m (first indexes))
      2 (view-get-2d m (first indexes) (second indexes))
      (error "Only 1D and 2D access supported"))))

(extend-protocol mp/PIndexedSetting
  ArrayView
  (set-1d [m row v] 
    (view-set! m row v) m)
  (set-2d [m row column v] 
    (view-set-2d! m row column v) m)
  (set-nd [m indexes v]
    (case (count indexes)
      1 (view-set! m (first indexes) v)
      2 (view-set-2d! m (first indexes) (second indexes) v)
      (error "Only 1D and 2D setting supported"))
    m)
  (is-mutable? [m] true))

(extend-protocol mp/PMatrixCloning
  ArrayView
  (clone [m] 
    (array-view (copy-contiguous m))))

;; ===================================================================================
;; Utility Functions
;; ===================================================================================

(defn view-info
  "Get information about an array view"
  [^ArrayView view]
  {:data-length (alength (.data view))
   :view-offset (.offset view)
   :view-length (.length view)
   :stride (.stride view)
   :shape (.shape view)
   :strides (.strides view)
   :contiguous? (contiguous? view)
   :memory-usage (* 8 (alength (.data view))) ; 8 bytes per double
   :view-memory-usage (* 8 (.length view))})

(defn memory-efficiency
  "Calculate memory efficiency of view vs copying"
  [^ArrayView view]
  (let [view-overhead (* 8 (.length view))
        copy-overhead (* 8 (alength (.data view)))
        efficiency (/ (double view-overhead) copy-overhead)]
    {:view-memory view-overhead
     :copy-memory copy-overhead
     :efficiency efficiency
     :savings-bytes (- copy-overhead view-overhead)
     :savings-percent (* 100 (- 1 efficiency))}))

(defn benchmark-view-vs-copy
  "Simple benchmark comparing view operations vs copying"
  [^ArrayView view operation-count]
  (let [start-time (System/nanoTime)
        _ (dotimes [_ operation-count] (view-get view 0))
        view-time (- (System/nanoTime) start-time)
        
        copied (copy-contiguous view)
        start-time2 (System/nanoTime)
        _ (dotimes [_ operation-count] (aget copied 0))
        copy-time (- (System/nanoTime) start-time2)]
    
    {:view-time-ns view-time
     :copy-time-ns copy-time
     :view-ops-per-sec (/ (* operation-count 1e9) view-time)
     :copy-ops-per-sec (/ (* operation-count 1e9) copy-time)
     :speedup (/ (double copy-time) view-time)}))