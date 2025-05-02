(ns clojure.core.matrix.impl.native-blas
  "Optimized implementation of core.matrix that delegates to native BLAS libraries
   when available. Falls back to default implementations when not possible.
   
   This implementation acts as a wrapper around other matrix implementations,
   detecting and optimizing operations where possible."
  (:require [clojure.core.matrix.protocols :as mp]
            [clojure.core.matrix.implementations :as imp]
            [clojure.core.matrix.utils :as u])
  #?(:clj (:import [java.util.concurrent atomic.AtomicBoolean])))

;; Flag to track if native libraries are available
#?(:clj (def ^:private native-available (AtomicBoolean. false)))

;; Detection of native libraries
#?(:clj 
(defn- try-load-native []
  (try
    (import 'org.jblas.DoubleMatrix)
    (import 'org.jblas.NativeBlas)
    (.set native-available true)
    true
    (catch Throwable e
      false))))

;; Try loading native libraries on initialization
#?(:clj (try-load-native))

(defrecord BlasWrapper [wrapped]
  mp/PImplementation
    (implementation-key [m] :native-blas)
    (meta-info [m]
      {:doc "Native BLAS optimized implementation wrapper"})
    (new-vector [m length] 
      (BlasWrapper. (mp/new-vector wrapped length)))
    (new-matrix [m rows columns] 
      (BlasWrapper. (mp/new-matrix wrapped rows columns)))
    (new-matrix-nd [m shape] 
      (BlasWrapper. (mp/new-matrix-nd wrapped shape)))
    (construct-matrix [m data]
      (BlasWrapper. (mp/construct-matrix wrapped data)))
    (supports-dimensionality? [m dims]
      (mp/supports-dimensionality? wrapped dims))
  
  ;; Forward dimensionality information to wrapped implementation
  mp/PDimensionInfo
    (dimensionality [m]
      (mp/dimensionality wrapped))
    (get-shape [m]
      (mp/get-shape wrapped))
    (is-scalar? [m]
      (mp/is-scalar? wrapped))
    (is-vector? [m]
      (mp/is-vector? wrapped))
    (dimension-count [m dimension-number]
      (mp/dimension-count wrapped dimension-number))
  
  ;; Forward basic access to wrapped implementation  
  mp/PIndexedAccess
    (get-1d [m row]
      (mp/get-1d wrapped row))
    (get-2d [m row column]
      (mp/get-2d wrapped row column))
    (get-nd [m indexes]
      (mp/get-nd wrapped indexes))
  
  mp/PIndexedSetting
    (set-1d [m row v]
      (BlasWrapper. (mp/set-1d wrapped row v)))
    (set-2d [m row column v]
      (BlasWrapper. (mp/set-2d wrapped row column v)))
    (set-nd [m indexes v]
      (BlasWrapper. (mp/set-nd wrapped indexes v)))
    (is-mutable? [m]
      (mp/is-mutable? wrapped))
  
  mp/PConversion
    (convert-to-nested-vectors [m]
      (mp/convert-to-nested-vectors wrapped))
  
  mp/PMatrixCloning
    (clone [m]
      (BlasWrapper. (mp/clone wrapped)))
      
  ;; ====================================================
  ;; Optimized BLAS operations
  ;; ====================================================
  
  #?(:clj
  mp/PBLASBase
    (gemm! [c trans-a? trans-b? alpha a b beta]
      ;; Only attempt BLAS acceleration if available and appropriate types/sizes
      (if (and (.get native-available)
               (mp/is-mutable? c)
               (== (mp/dimensionality c) 2)
               (== (mp/dimensionality a) 2)
               (== (mp/dimensionality b) 2))
        (try 
          ;; Attempt to use native BLAS dgemm
          (let [^org.jblas.DoubleMatrix ma (get-native-matrix a)
                ^org.jblas.DoubleMatrix mb (get-native-matrix b)
                ^org.jblas.DoubleMatrix mc (get-native-matrix c)
                m (mp/dimension-count c 0)
                n (mp/dimension-count c 1)
                k (if trans-a? 
                    (mp/dimension-count a 0)
                    (mp/dimension-count a 1))
                lda (stride-for a)
                ldb (stride-for b)
                ldc (stride-for c)
                alpha (double alpha)
                beta (double beta)]
            (org.jblas.NativeBlas/dgemm 
              (if trans-a? "T" "N")
              (if trans-b? "T" "N")
              m n k
              alpha
              (.data ma) 0 lda
              (.data mb) 0 ldb
              beta
              (.data mc) 0 ldc)
            c)
          (catch Throwable e
            ;; Fall back to default implementation
            (mp/gemm! (.wrapped c) trans-a? trans-b? alpha (.wrapped a) (.wrapped b) beta)))
        ;; Use default implementation when native BLAS not viable
        (mp/gemm! (.wrapped c) trans-a? trans-b? alpha (.wrapped a) (.wrapped b) beta)))
      
    (gemv! [c trans-a? alpha a b beta]
      ;; Only attempt BLAS acceleration if available and appropriate types/sizes
      (if (and (.get native-available)
               (mp/is-mutable? c)
               (== (mp/dimensionality a) 2)
               (== (mp/dimensionality b) 1)
               (== (mp/dimensionality c) 1))
        (try 
          ;; Attempt to use native BLAS dgemv
          (let [^org.jblas.DoubleMatrix ma (get-native-matrix a)
                ^doubles mb (mp/to-double-array b)
                ^doubles mc (mp/to-double-array c)
                m (mp/dimension-count a 0)
                n (mp/dimension-count a 1)
                lda (stride-for a)
                alpha (double alpha)
                beta (double beta)]
            (org.jblas.NativeBlas/dgemv
              (if trans-a? "T" "N")
              m n
              alpha
              (.data ma) 0 lda
              mb 0 1
              beta
              mc 0 1)
            c)
          (catch Throwable e
            ;; Fall back to default implementation
            (mp/gemv! (.wrapped c) trans-a? alpha (.wrapped a) (.wrapped b) beta)))
        ;; Use default implementation when native BLAS not viable
        (mp/gemv! (.wrapped c) trans-a? alpha (.wrapped a) (.wrapped b) beta))))
      
  ;; Optimized matrix multiplication using BLAS when possible
  mp/PMatrixMultiply
    (matrix-multiply [m a]
      #?(:clj
         (if (and (.get native-available)
                  (== (mp/dimensionality m) 2)
                  (or (== (mp/dimensionality a) 1)
                      (== (mp/dimensionality a) 2)))
           (try
             ;; Matrix-vector or matrix-matrix multiply using BLAS
             (let [res-shape (if (== (mp/dimensionality a) 1)
                               [(mp/dimension-count m 0)]
                               [(mp/dimension-count m 0) (mp/dimension-count a 1)])
                   result (mp/new-matrix-nd m res-shape)]
               (if (== (mp/dimensionality a) 1)
                 ;; Matrix-vector multiplication
                 (mp/gemv! result false 1.0 m a 0.0)
                 ;; Matrix-matrix multiplication
                 (mp/gemm! result false false 1.0 m a 0.0))
               result)
             (catch Throwable e
               ;; Fall back to default implementation
               (mp/matrix-multiply (.wrapped m) (if (instance? BlasWrapper a) (.wrapped a) a))))
           ;; Use default implementation when native BLAS not viable
           (mp/matrix-multiply (.wrapped m) (if (instance? BlasWrapper a) (.wrapped a) a)))
       
       :cljs
         ;; In ClojureScript, forward to wrapped implementation
         (mp/matrix-multiply (.wrapped m) (if (instance? BlasWrapper a) (.wrapped a) a))))
    
    (element-multiply [m a]
      ;; Element-wise multiplication - use default implementation
      (BlasWrapper. 
        (mp/element-multiply 
          (.wrapped m) 
          (if (instance? BlasWrapper a) (.wrapped a) a))))
)

;; Utility function to get native matrix format
#?(:clj
(defn- get-native-matrix [m]
  (if (instance? org.jblas.DoubleMatrix m)
    m
    (let [data (mp/to-double-array m)
          shape (mp/get-shape m)]
      (if (== (count shape) 2)
        (org.jblas.DoubleMatrix/create 
          (int (first shape)) 
          (int (second shape)) 
          data)
        (throw (ex-info "Cannot convert to native matrix - wrong dimensionality" 
                       {:shape shape})))))))

;; Utility function to get the stride for a matrix
#?(:clj
(defn- stride-for [m]
  (if (instance? org.jblas.DoubleMatrix m)
    (.stride ^org.jblas.DoubleMatrix m)
    (let [shape (mp/get-shape m)]
      (if (and (== (count shape) 2) (>= (second shape) 1))
        (second shape)
        1)))))

;; Helper function to create a BlasWrapper around a matrix
(defn wrap-blas
  "Wraps a matrix with BLAS optimization"
  [m]
  (if (instance? BlasWrapper m)
    m
    (BlasWrapper. m)))

;; Function to create a new matrix with BLAS optimization
(defn blas-matrix
  "Creates a new matrix with BLAS optimization"
  ([data]
   (wrap-blas (mp/construct-matrix [] data))))

;; Register implementation so it can be used
(imp/register-implementation (BlasWrapper. []))