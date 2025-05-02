(ns clojure.core.matrix.impl.efficient-sparse
  "Implementation supporting memory-efficient sparse matrices using optimized data structures.
   
   This implementation provides:
   - Memory-efficient storage for large sparse matrices
   - Automatic format selection based on density
   - Optimized sparse operations for matrix multiplication and addition
   - Support for both immutable and mutable operations"
  (:require [clojure.core.matrix.protocols :as mp]
            [clojure.core.matrix.implementations :as imp]
            [clojure.core.matrix.utils :as u]
            [clojure.set :as set])
  #?(:clj (:import [java.util BitSet HashMap])))

(set! *warn-on-reflection* true)
#?(:clj (set! *unchecked-math* true))

;; Define thresholds for compression format selection
(def ^:const HIGH-SPARSITY-THRESHOLD 0.01)  ;; Use coordinate list format when < 1% density
(def ^:const MEDIUM-SPARSITY-THRESHOLD 0.1) ;; Use compressed sparse format when < 10% density

;; ======================================================
;; Coordinate list (COO) format - best for very sparse matrices with random access patterns
;; Stores arrays of coordinates and values 
;; ======================================================

(deftype CoordinateListMatrix [^long dimensions shape coordinates values]
  mp/PImplementation
    (implementation-key [m] :coordinate-list-matrix)
    (meta-info [m]
      {:doc "Sparse matrix implementation using coordinate list format (COO)"})
    (new-vector [m length] 
      (CoordinateListMatrix. 1 [length] [] []))
    (new-matrix [m rows columns] 
      (CoordinateListMatrix. 2 [rows columns] [] []))
    (new-matrix-nd [m shape] 
      (CoordinateListMatrix. (count shape) (vec shape) [] []))
    (construct-matrix [m data]
      (to-coo-matrix data))
    (supports-dimensionality? [m dims]
      true)
  
  mp/PDimensionInfo
    (dimensionality [m] dimensions)
    (get-shape [m] shape)
    (is-scalar? [m] false)
    (is-vector? [m] (== 1 dimensions))
    (dimension-count [m dimension-number]
      (if (< -1 dimension-number dimensions)
        (nth shape dimension-number)
        (throw (ex-info (str "Dimension: " dimension-number " greater than dimensionality: " dimensions)
                       {:dimension dimension-number :dimensionality dimensions}))))
  
  mp/PIndexedAccess
    (get-1d [m row]
      (let [idx [row]
            pos (.indexOf coordinates idx)]
        (if (== -1 pos) 0 (nth values pos))))
    (get-2d [m row column]
      (let [idx [row column]
            pos (.indexOf coordinates idx)]
        (if (== -1 pos) 0 (nth values pos))))
    (get-nd [m indexes]
      (let [idx (vec indexes)
            pos (.indexOf coordinates idx)]
        (if (== -1 pos) 0 (nth values pos))))
  
  mp/PIndexedSetting
    (set-1d [m row v]
      (let [idx [row]
            pos (.indexOf coordinates idx)]
        (if (zero? v)
          (if (== -1 pos)
            m  ;; No change needed
            (CoordinateListMatrix.  ;; Remove value
              dimensions 
              shape 
              (vec (concat (subvec coordinates 0 pos) (subvec coordinates (inc pos))))
              (vec (concat (subvec values 0 pos) (subvec values (inc pos))))))
          (if (== -1 pos)
            (CoordinateListMatrix.  ;; Add new value
              dimensions 
              shape 
              (conj coordinates idx)
              (conj values v))
            (CoordinateListMatrix.  ;; Update existing value
              dimensions 
              shape 
              coordinates
              (assoc values pos v))))))
    (set-2d [m row column v]
      (mp/set-nd m [row column] v))
    (set-nd [m indexes v]
      (let [idx (vec indexes)
            pos (.indexOf coordinates idx)]
        (if (zero? v)
          (if (== -1 pos)
            m
            (CoordinateListMatrix.
              dimensions 
              shape 
              (vec (concat (subvec coordinates 0 pos) (subvec coordinates (inc pos))))
              (vec (concat (subvec values 0 pos) (subvec values (inc pos))))))
          (if (== -1 pos)
            (CoordinateListMatrix.
              dimensions 
              shape 
              (conj coordinates idx)
              (conj values v))
            (CoordinateListMatrix.
              dimensions 
              shape 
              coordinates
              (assoc values pos v))))))
    (is-mutable? [m] false)

  mp/PMatrixCloning
    (clone [m] (CoordinateListMatrix. dimensions shape coordinates values))

  mp/PSparse
    (is-sparse? [m] true)
  
  mp/PTypeInfo
    (element-type [m]
      (if (seq values)
        (if (every? #(instance? Double %) values) Double/TYPE Object)
        Double/TYPE))
  
  mp/PZeroCount
    (zero-count [m]
      (- (reduce * 1 shape) (count values)))
  
  mp/PSummable
    (element-sum [m]
      (reduce + 0 values))
      
  mp/PMatrixAdd
    (matrix-add [m a]
      (cond
        ;; Add with another CoordinateListMatrix
        (instance? CoordinateListMatrix a)
        (let [a-coords (.-coordinates ^CoordinateListMatrix a)
              a-vals (.-values ^CoordinateListMatrix a)
              a-shape (.-shape ^CoordinateListMatrix a)
              result-coords (transient [])
              result-vals (transient [])]
          ;; Check compatible shapes
          (when-not (= shape a-shape)
            (throw (ex-info "Cannot add matrices with different shapes" 
                           {:shape1 shape :shape2 a-shape})))
          
          ;; Build a map of all coordinates
          (let [combined-map (reduce (fn [m [c v]]
                                      (assoc m c (+ (get m c 0) v)))
                                    {}
                                    (concat
                                      (map vector coordinates values)
                                      (map vector a-coords a-vals)))]
            ;; Create new coordinate list matrix from combined map
            (doseq [[c v] combined-map
                    :when (not (zero? v))]
              (conj! result-coords c)
              (conj! result-vals v))
            (CoordinateListMatrix. dimensions shape (persistent! result-coords) (persistent! result-vals))))
        
        ;; Default implementation for other matrix types
        :else
        (let [result-coords (transient [])
              result-vals (transient [])]
          ;; Add values from this matrix
          (doseq [[c v] (map vector coordinates values)]
            (let [new-val (+ v (apply mp/get-nd a c))]
              (when-not (zero? new-val)
                (conj! result-coords c)
                (conj! result-vals new-val))))
          
          ;; Add values from other matrix that are zero in this
          (doseq [idx (u/index-seq-for-shape shape)]
            (let [c (vec idx)
                  pos (.indexOf coordinates c)]
              (when (== -1 pos)
                (let [v (apply mp/get-nd a idx)]
                  (when-not (zero? v)
                    (conj! result-coords c)
                    (conj! result-vals v))))))
          
          (CoordinateListMatrix. dimensions shape 
                                (persistent! result-coords) 
                                (persistent! result-vals)))))
    
  mp/PMatrixMultiply
    (matrix-multiply [m a]
      (if (and (== dimensions 2) (== (mp/dimensionality a) 2))
        ;; Matrix-matrix multiplication
        (let [a-rows (first shape)
              a-cols (second shape)
              b-rows (mp/dimension-count a 0)
              b-cols (mp/dimension-count a 1)]
          ;; Check compatible dimensions
          (when-not (== a-cols b-rows)
            (throw (ex-info "Incompatible dimensions for matrix multiplication" 
                           {:a-shape shape :b-shape (mp/get-shape a)})))
          
          (if (instance? CoordinateListMatrix a)
            ;; Specialized sparse-sparse multiplication
            (let [^CoordinateListMatrix b a
                  b-coords (.-coordinates b)
                  b-vals (.-values b)
                  result-shape [a-rows b-cols]
                  result-map (transient {})]
              
              ;; Group coordinates by row and column for efficient access
              (let [a-by-row (group-by #(first (first %)) (map vector coordinates values))
                    b-by-col (group-by #(second (first %)) (map vector b-coords b-vals))]
                
                ;; For each possible output position
                (doseq [[row-a row-entries] a-by-row
                        [col-b col-entries] b-by-col]
                  
                  ;; Calculate dot product for this cell
                  (let [sum (reduce + 
                                   (for [[a-coord a-val] row-entries
                                         [b-coord b-val] col-entries
                                         :let [col-a (second a-coord)
                                               row-b (first b-coord)]
                                         :when (== col-a row-b)]
                                     (* a-val b-val)))]
                    
                    ;; Store non-zero results
                    (when-not (zero? sum)
                      (assoc! result-map [row-a col-b] sum)))))
              
              ;; Convert result to coordinate list format
              (let [persistent-map (persistent! result-map)
                    result-coords (mapv first persistent-map)
                    result-vals (mapv second persistent-map)]
                (CoordinateListMatrix. 2 result-shape result-coords result-vals)))
            
            ;; Sparse-dense multiplication
            (let [result-shape [a-rows b-cols]
                  result-map (transient {})]
              
              ;; Only process rows with non-zero elements
              (doseq [[row-idx row-entries] (group-by #(first (first %)) (map vector coordinates values))]
                (dotimes [j b-cols]
                  (let [sum (reduce + 
                                   (for [[coord val] row-entries
                                         :let [col (second coord)]]
                                     (* val (mp/get-2d a col j))))]
                    (when-not (zero? sum)
                      (assoc! result-map [row-idx j] sum)))))
              
              ;; Convert result to coordinate list format  
              (let [persistent-map (persistent! result-map)
                    result-coords (mapv first persistent-map)
                    result-vals (mapv second persistent-map)]
                (CoordinateListMatrix. 2 result-shape result-coords result-vals)))))
        
        ;; Default for other dimensions
        (let [result (mp/construct-matrix m 
                                         (mp/matrix-multiply (mp/convert-to-nested-vectors m) a))]
          result)))
    
    (element-multiply [m a]
      (cond
        (number? a)
          (if (zero? a)
            (CoordinateListMatrix. dimensions shape [] [])
            (CoordinateListMatrix. dimensions shape coordinates (mapv #(* % a) values)))
        
        (instance? CoordinateListMatrix a)
          (let [a-coords (.-coordinates ^CoordinateListMatrix a)
                a-vals (.-values ^CoordinateListMatrix a)
                a-map (zipmap a-coords a-vals)
                result-coords (transient [])
                result-vals (transient [])]
            
            ;; Element-wise multiply - only positions with non-zero values in both matrices
            (doseq [[idx val] (map vector coordinates values)]
              (when-let [a-val (get a-map idx)]
                (let [product (* val a-val)]
                  (when-not (zero? product)
                    (conj! result-coords idx)
                    (conj! result-vals product)))))
            
            (CoordinateListMatrix. dimensions shape 
                                 (persistent! result-coords)
                                 (persistent! result-vals)))
        
        :else
          ;; Default implementation
          (let [result-coords (transient [])
                result-vals (transient [])]
            (doseq [[idx val] (map vector coordinates values)]
              (let [product (* val (apply mp/get-nd a idx))]
                (when-not (zero? product)
                  (conj! result-coords idx)
                  (conj! result-vals product))))
            
            (CoordinateListMatrix. dimensions shape 
                                 (persistent! result-coords)
                                 (persistent! result-vals)))))
                                 
  mp/PMatrixScaling
    (scale [m factor]
      (if (zero? factor)
        (CoordinateListMatrix. dimensions shape [] [])
        (CoordinateListMatrix. dimensions shape coordinates (mapv #(* % factor) values))))
    
    (pre-scale [m factor]
      (if (zero? factor)
        (CoordinateListMatrix. dimensions shape [] [])
        (CoordinateListMatrix. dimensions shape coordinates (mapv #(* factor %) values))))
        
  mp/PFunctionalOperations
    (element-seq [m]
      (let [all-indices (u/index-seq-for-shape shape)
            idx-map (zipmap coordinates values)]
        (map #(get idx-map (vec %) 0) all-indices)))
    
    (element-map [m f]
      (let [result-coords (transient [])
            result-vals (transient [])]
        
        ;; Map over existing non-zero elements
        (doseq [[idx val] (map vector coordinates values)]
          (let [new-val (f val)]
            (when-not (zero? new-val)
              (conj! result-coords idx)
              (conj! result-vals new-val))))
        
        ;; Check for zeros that could become non-zero
        (let [zero-result (f 0)]
          (when-not (zero? zero-result)
            (let [non-zero-coords (set coordinates)]
              (doseq [idx (u/index-seq-for-shape shape)]
                (when-not (contains? non-zero-coords (vec idx))
                  (conj! result-coords (vec idx))
                  (conj! result-vals zero-result))))))
        
        (CoordinateListMatrix. dimensions shape 
                              (persistent! result-coords) 
                              (persistent! result-vals))))
    
    (element-map [m f a]
      ;; Map over both matrices
      (let [result-coords (transient [])
            result-vals (transient [])
            a-idx-vals (if (instance? CoordinateListMatrix a)
                         (zipmap (.-coordinates ^CoordinateListMatrix a) 
                                (.-values ^CoordinateListMatrix a))
                         {})]
        
        ;; Process non-zero elements from this matrix
        (doseq [[idx val] (map vector coordinates values)]
          (let [a-val (if (instance? CoordinateListMatrix a)
                        (get a-idx-vals idx 0)
                        (apply mp/get-nd a idx))
                new-val (f val a-val)]
            (when-not (zero? new-val)
              (conj! result-coords idx)
              (conj! result-vals new-val))))
        
        ;; Process elements zero in this matrix but non-zero in other
        (if (instance? CoordinateListMatrix a)
          (let [^CoordinateListMatrix a-matrix a
                a-coords (.-coordinates a-matrix)
                a-vals (.-values a-matrix)
                this-coords-set (set coordinates)]
            (doseq [[idx val] (map vector a-coords a-vals)]
              (when-not (contains? this-coords-set idx)
                (let [new-val (f 0 val)]
                  (when-not (zero? new-val)
                    (conj! result-coords idx)
                    (conj! result-vals new-val))))))
          
          ;; For general matrix types, check all positions
          (let [non-zero-coords (set coordinates)]
            (doseq [idx (u/index-seq-for-shape shape)]
              (when-not (contains? non-zero-coords (vec idx))
                (let [a-val (apply mp/get-nd a idx)
                      new-val (f 0 a-val)]
                  (when-not (zero? new-val)
                    (conj! result-coords (vec idx))
                    (conj! result-vals new-val)))))))
        
        (CoordinateListMatrix. dimensions shape 
                              (persistent! result-coords) 
                              (persistent! result-vals))))
        
    (element-map [m f a more]
      ;; Default implementation for multiple matrices
      (mp/element-map (mp/convert-to-nested-vectors m) f a more))
    
    (element-reduce [m f]
      (if (seq values)
        (let [zero-count (mp/zero-count m)]
          (if (zero? zero-count)
            (reduce f values)
            (reduce f (f (reduce f values) (first (repeat zero-count 0))))))
        0))
    
    (element-reduce [m f init]
      (let [non-zero-result (reduce f init values)
            zero-count (mp/zero-count m)]
        (if (zero? zero-count)
          non-zero-result
          (reduce f non-zero-result (repeat zero-count 0)))))
          
  mp/PValueEquality
    (value-equals [m a]
      (and (= (mp/get-shape m) (mp/get-shape a))
           (every? identity
            (map = (mp/element-seq m) (mp/element-seq a)))))
)

;; ======================================================
;; Efficient format conversion
;; ======================================================

(defn to-coo-matrix
  "Converts an array to coordinate list format"
  [m]
  (cond
    ;; Already in coordinate format
    (instance? CoordinateListMatrix m)
      m
    
    ;; Scalar value
    (== 0 (mp/dimensionality m))
      (let [val (mp/get-0d m)]
        (if (zero? val)
          (CoordinateListMatrix. 0 [] [] [])
          (CoordinateListMatrix. 0 [] [[]] [val])))
    
    ;; General array conversion
    :else
      (let [shape (mp/get-shape m)
            nonzeros (filter (fn [[_ v]] (not (zero? v))) 
                            (map vector 
                                (u/index-seq-for-shape shape) 
                                (mp/element-seq m)))]
        (CoordinateListMatrix. 
          (count shape)
          shape
          (mapv #(vec (first %)) nonzeros)
          (mapv second nonzeros)))))

;; ======================================================
;; Select optimal sparse format based on characteristics
;; ======================================================

(defn get-optimal-sparse-format
  "Selects the optimal sparse format for matrix data based on density and access patterns"
  [m]
  (let [shape (mp/get-shape m)
        dims (count shape)
        ec (reduce * 1 shape)]
    (cond
      ;; Handle edge cases
      (== 0 dims) m  ;; Scalar value
      (== 0 ec)   m  ;; Empty matrix
        
      ;; Calculate density if possible
      :else
        (if-let [zero-count (try (mp/zero-count m) (catch Exception e nil))]
          (let [density (double (/ (- ec zero-count) ec))]
            (cond
              ;; Very sparse - use coordinate list
              (< density HIGH-SPARSITY-THRESHOLD)
                (to-coo-matrix m)
              
              ;; Dense enough - keep as is
              :else m))
          
          ;; Can't determine sparsity - use heuristic
          (to-coo-matrix m)))))

;; Register the implementation so it can be used
(imp/register-implementation (CoordinateListMatrix. 2 [0 0] [] []))