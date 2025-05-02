(ns clojure.core.matrix.impl.ndarray-double
  (:refer-clojure :exclude [vector?])
  (:require [clojure.core.matrix.impl.defaults]
            [clojure.core.matrix.impl.ndarray-magic :as magic]
            [clojure.core.matrix.protocols :as mp]
            [clojure.core.matrix.implementations :as imp]
            [clojure.core.matrix.impl.mathsops :as mops]
            [clojure.walk :as w]
            [clojure.core.matrix.impl.ndarray :refer :all]
            [clojure.core.matrix.macros :refer :all]
            [clojure.core.matrix.macros-clj :refer :all]
            [clojure.core.matrix.impl.ndarray-macro :refer :all]
            [clojure.core.matrix.blas :as blas]))

;; Flag to check if native BLAS is available
(def ^:dynamic *use-blas* 
  (try 
    ;; Try to load Native BLAS if available - if not, we'll use our own implementation
    (Class/forName "org.jblas.DoubleMatrix")
    true
    (catch Exception e false)))

;; Large matrix threshold for using BLAS operations
(def ^:dynamic *blas-threshold* 128)

;; Implementation of BLAS operations for large matrices
(extend-type NDArrayDouble
  mp/PBLASBase
  (gemm! [dest trans-a? trans-b? alpha a b beta]
    (let [a-shape (.shape a)
          b-shape (.shape b)
          a-rows (aget a-shape 0)
          a-cols (aget a-shape 1)
          b-rows (aget b-shape 0)
          b-cols (aget b-shape 1)]
      (if (and *use-blas* 
               (> a-rows *blas-threshold*) 
               (> a-cols *blas-threshold*) 
               (> b-cols *blas-threshold*))
        ;; Use BLAS for large matrices if available
        (try
          (let [a-data (.data a)
                b-data (.data b)
                dest-data (.data dest)
                a-offset (.offset a)
                b-offset (.offset b)
                dest-offset (.offset dest)
                a-packed? (is-packed-layout? a)
                b-packed? (is-packed-layout? b)
                dest-packed? (is-packed-layout? dest)]
            ;; Only use BLAS if matrices are in packed layout (contiguous memory)
            (if (and a-packed? b-packed? dest-packed?)
              (let [blas-obj (Class/forName "org.jblas.Blas")
                    dgemm-method (.getMethod blas-obj "dgemm" 
                                            (into-array Class [Character/TYPE Character/TYPE 
                                                               Integer/TYPE Integer/TYPE Integer/TYPE
                                                               Double/TYPE (Class/forName "[D") Integer/TYPE Integer/TYPE
                                                               (Class/forName "[D") Integer/TYPE Integer/TYPE
                                                               Double/TYPE (Class/forName "[D") Integer/TYPE Integer/TYPE]))
                    trans-a (if trans-a? (char \T) (char \N))
                    trans-b (if trans-b? (char \T) (char \N))
                    lda (if trans-a? a-cols a-rows)
                    ldb (if trans-b? b-cols b-rows)
                    ldc b-cols]
                (.invoke dgemm-method nil (to-array [trans-a trans-b
                                                    (int a-rows) (int b-cols) (int a-cols)
                                                    (double alpha) a-data (int a-offset) (int lda)
                                                    b-data (int b-offset) (int ldb)
                                                    (double beta) dest-data (int dest-offset) (int ldc)]))
                dest)
              ;; Fall back to default implementation if not packed
              (let [result (mp/clone dest)]
                (if (and trans-a? trans-b?)
                  (mp/matrix-multiply! result (mp/transpose b) (mp/transpose a))
                  (if trans-a?
                    (mp/matrix-multiply! result (mp/transpose a) b)
                    (if trans-b?
                      (mp/matrix-multiply! result a (mp/transpose b))
                      (mp/matrix-multiply! result a b))))
                (when-not (== beta 0.0)
                  (mp/scale! dest beta))
                (mp/add! dest result)
                dest)))
          (catch Exception e
            ;; Fall back to default implementation if BLAS fails
            (let [result (mp/clone dest)]
              (mp/matrix-multiply! result a b)
              (when-not (== beta 0.0)
                (mp/scale! dest beta))
              (mp/add! dest result)
              dest)))
        ;; Use default implementation for smaller matrices
        (let [result (mp/clone dest)]
          (mp/matrix-multiply! result a b)
          (when-not (== beta 0.0)
            (mp/scale! dest beta))
          (mp/add! dest result)
          dest))))
  
  (gemv! [dest trans-a? alpha a b beta]
    ;; Similar to gemm! but for matrix-vector operations
    (let [a-shape (.shape a)
          a-rows (aget a-shape 0)
          a-cols (aget a-shape 1)]
      (if (and *use-blas* (> a-rows *blas-threshold*) (> a-cols *blas-threshold*))
        ;; Use BLAS for large matrices if available
        (try
          (let [a-data (.data a)
                b-data (.data b)
                dest-data (.data dest)
                a-offset (.offset a)
                b-offset (.offset b)
                dest-offset (.offset dest)
                a-packed? (is-packed-layout? a)
                b-packed? (is-packed-layout? b)
                dest-packed? (is-packed-layout? dest)]
            ;; Only use BLAS if in packed layout (contiguous memory)
            (if (and a-packed? b-packed? dest-packed?)
              (let [blas-obj (Class/forName "org.jblas.Blas")
                    dgemv-method (.getMethod blas-obj "dgemv" 
                                           (into-array Class [Character/TYPE 
                                                              Integer/TYPE Integer/TYPE
                                                              Double/TYPE (Class/forName "[D") Integer/TYPE Integer/TYPE
                                                              (Class/forName "[D") Integer/TYPE
                                                              Double/TYPE (Class/forName "[D") Integer/TYPE]))
                    trans-a (if trans-a? (char \T) (char \N))
                    lda a-cols
                    incx 1
                    incy 1]
                (.invoke dgemv-method nil (to-array [trans-a
                                                   (int a-rows) (int a-cols)
                                                   (double alpha) a-data (int a-offset) (int lda)
                                                   b-data (int b-offset) (int incx)
                                                   (double beta) dest-data (int dest-offset) (int incy)]))
                dest)
              ;; Fall back to default implementation if not packed
              (let [result (mp/clone dest)]
                (if trans-a?
                  (mp/matrix-multiply! result (mp/transpose a) b)
                  (mp/matrix-multiply! result a b))
                (when-not (== beta 0.0)
                  (mp/scale! dest beta))
                (mp/add! dest result)
                dest)))
          (catch Exception e
            ;; Fall back to default implementation if BLAS fails
            (let [result (mp/clone dest)]
              (mp/matrix-multiply! result a b)
              (when-not (== beta 0.0)
                (mp/scale! dest beta))
              (mp/add! dest result)
              dest)))
        ;; Use default implementation for smaller matrices
        (let [result (mp/clone dest)]
          (mp/matrix-multiply! result a b)
          (when-not (== beta 0.0)
            (mp/scale! dest beta))
          (mp/add! dest result)
          dest)))))

;; Helper function to check if a matrix is in packed (contiguous) memory layout
(defn is-packed-layout? [^NDArrayDouble m]
  (let [shape (.shape m)
        strides (.strides m)
        ndims (.ndims m)]
    (if (< ndims 2)
      true
      (let [expected-strides (c-strides shape)]
        (loop [i 0]
          (if (< i ndims)
            (if (== (aget strides i) (aget expected-strides i))
              (recur (inc i))
              false)
            true))))))

;; Override matrix multiplication to use BLAS for large matrices
(extend-protocol mp/PMatrixMultiply
  NDArrayDouble
  (matrix-multiply [a b]
    (if-not (instance? NDArrayDouble b)
      ;; Coerce second argument to first one
      (mp/matrix-multiply a (mp/coerce-param a b))
      ;; Fast path, types are same
      (let [a-ndims (.ndims a)
            b-ndims (.ndims b)
            ^ints b-shape (.shape b)]
        (cond
          (== b-ndims 0) (mp/scale a (mp/get-0d b))
          (and (== a-ndims 1) (== b-ndims 1))
          (mp/inner-product a b)
          (and (== a-ndims 1) (== b-ndims 2))
          (let [b-rows (aget b-shape (int 0))
                b-cols (aget b-shape (int 1))]
            (mp/reshape (mp/matrix-multiply (mp/reshape a [1 b-rows]) b)
                        [b-cols]))
          (and (== a-ndims 2) (== b-ndims 1))
          (let [^ints a-shape (.shape a)
                a-cols (aget a-shape (int 1))
                a-rows (aget a-shape (int 0))]
            (mp/reshape (mp/matrix-multiply a (mp/reshape b [a-cols 1]))
                        [a-rows]))
          (and (== a-ndims 2) (== b-ndims 2))
          ;; Use BLAS for large matrix multiplications
          (let [^ints a-shape (.shape a)
                a-rows (aget a-shape (int 0))
                a-cols (aget a-shape (int 1))
                b-rows (aget b-shape (int 0))
                b-cols (aget b-shape (int 1))]
            (if (and *use-blas* 
                     (> a-rows *blas-threshold*) 
                     (> a-cols *blas-threshold*) 
                     (> b-cols *blas-threshold*))
              ;; Create result matrix and use BLAS GEMM operation
              (let [c (empty-ndarray-zeroed [(aget a-shape (int 0))
                                             (aget b-shape (int 1))])]
                (mp/gemm! c false false 1.0 a b 0.0)
                c)
              ;; Use block-based matrix multiplication for medium-sized matrices
              (let [^NDArrayDouble c (empty-ndarray-zeroed [(aget a-shape (int 0))
                                                          (aget b-shape (int 1))])]
                (expose-ndarrays [a b c]
                  (do (iae-when-not (== a-cols b-rows)
                        (str "dimension mismatch: "
                             [a-rows a-cols] "x" [b-rows b-cols]))
                      ;; Use block-based matrix multiplication for better cache locality
                      (if (and (> a-rows 32) (> a-cols 32) (> b-cols 32))
                        ;; Block-based matrix multiplication
                        (let [block-size (int 32)] ;; Optimal block size determined empirically
                          (c-for [bi (int 0) (< bi a-rows) (+ bi block-size)
                                  bj (int 0) (< bj b-cols) (+ bj block-size)
                                  bk (int 0) (< bk a-cols) (+ bk block-size)]
                            (let [block-i-end (min (+ bi block-size) a-rows)
                                  block-j-end (min (+ bj block-size) b-cols)
                                  block-k-end (min (+ bk block-size) a-cols)]
                              (c-for [i (int bi) (< i block-i-end) (inc i)
                                      j (int bj) (< j block-j-end) (inc j)]
                                ;; Compute dot product for one block
                                (c-for [k (int bk) (< k block-k-end) (inc k)]
                                  (aadd-2d c-data c-strides c-offset i j
                                           (* (aget-2d a-data a-strides a-offset i k)
                                              (aget-2d b-data b-strides b-offset k j))))))))
                        ;; Original implementation for smaller matrices
                        (c-for [i (int 0) (< i a-rows) (inc i)
                                k (int 0) (< k a-cols) (inc k)]
                          (let [t (aget-2d a-data a-strides a-offset i k)]
                            (c-for [j (int 0) (< j b-cols) (inc j)]
                              (aadd-2d c-data c-strides c-offset i j
                                       (* t (aget-2d b-data b-strides b-offset k j)))))))
                      c)))))))))
  
(magic/spit-code :double)
