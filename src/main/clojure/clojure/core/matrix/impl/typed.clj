(ns clojure.core.matrix.impl.typed
  "Type-safe matrix operations with compile-time and runtime shape checking.
   
   This namespace provides enhanced type safety for matrix operations through:
   - Shape-aware type annotations
   - Compile-time dimension checking (when possible)
   - Runtime shape validation with clear error messages
   - Type-preserving operations
   - Generic shape polymorphism"
  (:require [clojure.core.matrix.protocols :as mp]
            [clojure.core.matrix.macros :refer [error]]
            [clojure.spec.alpha :as s]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

;; ===================================================================================
;; Shape and Type Specifications
;; ===================================================================================

(s/def ::dimension pos-int?)
(s/def ::shape (s/coll-of ::dimension :kind vector?))
(s/def ::scalar number?)
(s/def ::matrix-1d (s/and coll? #(== 1 (mp/dimensionality %))))
(s/def ::matrix-2d (s/and coll? #(== 2 (mp/dimensionality %))))
(s/def ::matrix-nd (s/and coll? #(>= (mp/dimensionality %) 1)))

;; Shape-specific specs
(s/def ::vector (s/and ::matrix-1d #(s/valid? ::shape (mp/get-shape %))))
(s/def ::square-matrix (s/and ::matrix-2d 
                             #(let [[rows cols] (mp/get-shape %)]
                                (== rows cols))))

;; Parametric shape specs
(defn vector-of-length [n]
  (s/and ::vector #(== n (first (mp/get-shape %)))))

(defn matrix-of-shape [rows cols]
  (s/and ::matrix-2d #(= [rows cols] (mp/get-shape %))))

(defn matrix-with-rows [rows]
  (s/and ::matrix-2d #(== rows (first (mp/get-shape %)))))

(defn matrix-with-cols [cols]
  (s/and ::matrix-2d #(== cols (second (mp/get-shape %)))))

;; ===================================================================================
;; Shape Metadata and Annotations
;; ===================================================================================

(defn with-shape-meta
  "Attach shape metadata to a matrix"
  [matrix shape]
  (with-meta matrix {:shape shape
                     :typed true
                     :validated (System/currentTimeMillis)}))

(defn get-shape-meta
  "Get shape metadata from a matrix"
  [matrix]
  (:shape (meta matrix)))

(defn typed-matrix?
  "Check if matrix has type metadata"
  [matrix]
  (:typed (meta matrix)))

(defn shape-compatible?
  "Check if actual shape matches expected shape"
  [matrix expected-shape]
  (let [actual-shape (mp/get-shape matrix)]
    (= actual-shape expected-shape)))

;; ===================================================================================
;; Shape Validation and Error Reporting  
;; ===================================================================================

(defn validate-shape
  "Validate matrix shape with detailed error reporting"
  [matrix expected-shape operation-name]
  (let [actual-shape (mp/get-shape matrix)]
    (when-not (= actual-shape expected-shape)
      (error (format "%s: Shape mismatch. Expected %s, got %s"
                     operation-name expected-shape actual-shape)))
    matrix))

(defn validate-dimensions
  "Validate that matrices have compatible dimensions for an operation"
  [operation & matrices]
  (case operation
    :multiply
    (let [[a b] matrices
          [m k] (mp/get-shape a)
          [k2 n] (mp/get-shape b)]
      (when-not (== k k2)
        (error (format "Matrix multiply: incompatible dimensions. [%d×%d] × [%d×%d]" 
                       m k k2 n)))
      (vector a b [m n]))
    
    :add
    (let [shapes (map mp/get-shape matrices)]
      (when-not (apply = shapes)
        (error (format "Matrix addition: all matrices must have same shape. Got: %s"
                       (vec shapes))))
      (cons (vec matrices) [(first shapes)]))
    
    :element-wise
    (let [shapes (map mp/get-shape matrices)]
      (when-not (apply = shapes)
        (error (format "Element-wise operation: all matrices must have same shape. Got: %s"
                       (vec shapes))))
      (cons (vec matrices) [(first shapes)]))
    
    (error (str "Unknown operation for dimension validation: " operation))))

;; ===================================================================================
;; Type-Safe Matrix Operations
;; ===================================================================================

(defmacro deftyped
  "Define a type-safe matrix operation with shape checking"
  [name doc-string arg-specs & body]
  `(defn ~name
     ~doc-string
     ~@(for [[args shape-spec] arg-specs]
         `(~args
           (let [validated# (validate-typed-args ~shape-spec ~args)]
             (with-shape-meta
               (do ~@body)
               ~(if (keyword? shape-spec)
                  `(infer-result-shape ~shape-spec ~args)
                  shape-spec)))))))

(defn validate-typed-args
  "Validate arguments according to shape specifications"
  [shape-spec args]
  (case shape-spec
    :same-shape
    (let [shapes (map mp/get-shape args)]
      (when-not (apply = shapes)
        (error (format "All arguments must have same shape. Got: %s" (vec shapes))))
      args)
    
    :matrix-multiply
    (let [[a b] args]
      (validate-dimensions :multiply a b)
      args)
    
    :vector-dot
    (let [[a b] args]
      (when-not (and (mp/is-vector? a) (mp/is-vector? b))
        (error "Vector dot product requires two vectors"))
      (when-not (== (mp/dimension-count a 0) (mp/dimension-count b 0))
        (error (format "Vector lengths must match. Got %d and %d"
                       (mp/dimension-count a 0) (mp/dimension-count b 0))))
      args)
    
    ;; Default: no validation
    args))

(defn infer-result-shape
  "Infer the result shape for an operation"
  [operation args]
  (case operation
    :same-shape (mp/get-shape (first args))
    :matrix-multiply (let [[a b] args
                           [m _] (mp/get-shape a)
                           [_ n] (mp/get-shape b)]
                       [m n])
    :vector-dot []  ; scalar result
    :transpose (reverse (mp/get-shape (first args)))
    (mp/get-shape (first args))))

;; ===================================================================================
;; Typed Matrix Constructors
;; ===================================================================================

(defn typed-vector
  "Create a typed vector with specified length"
  [length data]
  (when-not (== length (count data))
    (error (format "Data length %d doesn't match specified length %d" 
                   (count data) length)))
  (with-shape-meta (mp/matrix data) [length]))

(defn typed-matrix
  "Create a typed matrix with specified shape"
  [rows cols data]
  (let [matrix (mp/matrix data)
        actual-shape (mp/get-shape matrix)]
    (when-not (= [rows cols] actual-shape)
      (error (format "Data shape %s doesn't match specified shape [%d %d]"
                     actual-shape rows cols)))
    (with-shape-meta matrix [rows cols])))

(defn typed-zeros
  "Create a typed zero matrix with specified shape"
  [& shape]
  (with-shape-meta (mp/zero-matrix shape) (vec shape)))

(defn typed-ones
  "Create a typed ones matrix with specified shape"
  [& shape]
  (let [matrix (mp/matrix (repeatedly (reduce * shape) (constantly 1)))]
    (with-shape-meta (mp/reshape matrix shape) (vec shape))))

(defn typed-identity
  "Create a typed identity matrix"
  [size]
  (with-shape-meta (mp/identity-matrix size) [size size]))

(defn typed-random
  "Create a typed random matrix with specified shape"
  [& shape]
  (with-shape-meta (mp/matrix (repeatedly (reduce * shape) rand)) (vec shape)))

;; ===================================================================================
;; Type-Preserving Operations
;; ===================================================================================

(deftyped typed-multiply
  "Type-safe matrix multiplication with shape validation"
  [[[a b] :matrix-multiply]]
  (mp/matrix-multiply a b))

(deftyped typed-add
  "Type-safe matrix addition with shape validation"
  [[[a b] :same-shape]]
  (mp/add a b))

(deftyped typed-subtract
  "Type-safe matrix subtraction with shape validation"
  [[[a b] :same-shape]]
  (mp/sub a b))

(deftyped typed-element-multiply
  "Type-safe element-wise multiplication with shape validation"
  [[[a b] :same-shape]]
  (mp/element-multiply a b))

(deftyped typed-element-divide
  "Type-safe element-wise division with shape validation"
  [[[a b] :same-shape]]
  (mp/element-divide a b))

(deftyped typed-dot
  "Type-safe vector dot product with length validation"
  [[[a b] :vector-dot]]
  (mp/dot a b))

(deftyped typed-transpose
  "Type-safe matrix transpose"
  [[[m] :transpose]]
  (mp/transpose m))

(defn typed-scale
  "Type-safe scalar multiplication (preserves shape)"
  [matrix scalar]
  (let [shape (mp/get-shape matrix)]
    (with-shape-meta (mp/scale matrix scalar) shape)))

(defn typed-slice
  "Type-safe matrix slicing with shape inference"
  [matrix & slice-specs]
  (let [result (apply mp/slice matrix slice-specs)
        result-shape (mp/get-shape result)]
    (with-shape-meta result result-shape)))

;; ===================================================================================
;; Generic Shape Operations
;; ===================================================================================

(defmacro with-shape-constraint
  "Execute body with shape constraint checking"
  [constraint-map & body]
  `(let [~@(mapcat (fn [[var shape]]
                     [var `(validate-shape ~var ~shape "shape-constraint")])
                   constraint-map)]
     ~@body))

(defn generic-operation
  "Generic typed operation that preserves or transforms shapes"
  [op-fn shape-transform-fn & matrices]
  (let [validated-matrices (vec matrices)
        result (apply op-fn validated-matrices)
        result-shape (shape-transform-fn (map mp/get-shape validated-matrices))]
    (with-shape-meta result result-shape)))

;; ===================================================================================
;; Shape Inference and Checking Macros
;; ===================================================================================

(defmacro defshape
  "Define a shape alias for reuse"
  [name shape-expr]
  `(def ~(with-meta name {:shape true}) ~shape-expr))

(defmacro let-shaped
  "Let binding with shape validation"
  [bindings & body]
  (let [binding-pairs (partition 2 bindings)
        validation-code (mapcat (fn [[var expr]]
                                  (if (and (symbol? var) (:shape (meta var)))
                                    [var `(validate-shape ~expr ~(:shape (meta var)) ~(str var))]
                                    [var expr]))
                                binding-pairs)]
    `(let [~@validation-code]
       ~@body)))

(defmacro typed-fn
  "Define a function with typed parameters"
  [name params & body]
  (let [param-validations (map (fn [param]
                                 (if (:shape (meta param))
                                   `(validate-shape ~param ~(:shape (meta param)) ~(str name))
                                   param))
                               params)]
    `(defn ~name [~@params]
       (let [~@(interleave params param-validations)]
         ~@body))))

;; ===================================================================================
;; Runtime Type Checking Integration
;; ===================================================================================

(defn enable-shape-checking!
  "Enable runtime shape checking for all operations"
  []
  (alter-var-root #'mp/*shape-checking* (constantly true)))

(defn disable-shape-checking!
  "Disable runtime shape checking for performance"
  []
  (alter-var-root #'mp/*shape-checking* (constantly false)))

(defn with-shape-checking
  "Execute body with shape checking enabled"
  [enabled? & body]
  (binding [mp/*shape-checking* enabled?]
    (doall body)))

;; ===================================================================================
;; Error Reporting and Debugging
;; ===================================================================================

(defn shape-trace
  "Add shape tracing to operations for debugging"
  [operation & args]
  (let [input-shapes (map mp/get-shape args)]
    (println (format "SHAPE TRACE: %s inputs: %s" operation input-shapes))
    (let [result (apply operation args)
          output-shape (mp/get-shape result)]
      (println (format "SHAPE TRACE: %s output: %s" operation output-shape))
      result)))

(defn describe-matrix
  "Provide detailed description of matrix type and shape"
  [matrix]
  {:implementation (mp/implementation-key matrix)
   :shape (mp/get-shape matrix)
   :dimensionality (mp/dimensionality matrix)
   :element-count (mp/element-count matrix)
   :typed? (typed-matrix? matrix)
   :shape-meta (get-shape-meta matrix)
   :element-type (type (mp/get-0d (mp/slice matrix 0)))})

;; ===================================================================================
;; Integration with core.matrix
;; ===================================================================================

(defn wrap-with-typing
  "Wrap an existing core.matrix implementation with type checking"
  [base-impl]
  (reify
    mp/PImplementation
    (implementation-key [_] (keyword (str (mp/implementation-key base-impl) "-typed")))
    (meta-info [_] (assoc (mp/meta-info base-impl) :typed true))
    (construct-matrix [_ data] 
      (let [matrix (mp/construct-matrix base-impl data)]
        (with-shape-meta matrix (mp/get-shape matrix))))
    (new-vector [_ length] 
      (with-shape-meta (mp/new-vector base-impl length) [length]))
    (new-matrix [_ rows columns] 
      (with-shape-meta (mp/new-matrix base-impl rows columns) [rows columns]))
    (new-matrix-nd [_ shape] 
      (with-shape-meta (mp/new-matrix-nd base-impl shape) shape))
    (supports-dimensionality? [_ dims] (mp/supports-dimensionality? base-impl dims))
    
    mp/PMatrixMultiply
    (matrix-multiply [_ a b] 
      (typed-multiply a b))
    (element-multiply [_ a b] 
      (typed-element-multiply a b))
    
    mp/PMatrixAdd
    (matrix-add [_ a b] 
      (typed-add a b))
    (matrix-sub [_ a b] 
      (typed-subtract a b))
    
    mp/PVectorOps
    (vector-dot [_ a b] 
      (typed-dot a b))
    
    mp/PMatrixScaling
    (scale [_ m factor] 
      (typed-scale m factor))
    
    mp/PTranspose
    (transpose [_ m] 
      (typed-transpose m))))

;; ===================================================================================
;; Example Usage and Patterns
;; ===================================================================================

(comment
  ;; Example usage patterns
  
  ;; Create typed matrices
  (def ^{:shape [3 3]} A (typed-matrix 3 3 [[1 2 3] [4 5 6] [7 8 9]]))
  (def ^{:shape [3 2]} B (typed-matrix 3 2 [[1 2] [3 4] [5 6]]))
  
  ;; Type-safe operations
  (def C (typed-multiply A (typed-transpose B)))  ; [3×3] × [2×3] -> [3×2]
  
  ;; Shape-constrained operations
  (with-shape-constraint {A [3 3] B [3 3]}
    (typed-add A B))
  
  ;; Generic operations with shape transformation
  (generic-operation mp/matrix-multiply 
                     (fn [shapes] (let [[[m _] [_ n]] shapes] [m n]))
                     A (typed-transpose B))
  
  ;; Debugging and inspection
  (describe-matrix A)
  (shape-trace typed-multiply A (typed-transpose B)))