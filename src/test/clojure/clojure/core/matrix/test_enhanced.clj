(ns clojure.core.matrix.test-enhanced
  "Test suite for enhanced core.matrix functionality"
  (:require [clojure.test :refer :all]
            [clojure.core.matrix.enhanced :as enhanced]
            [clojure.core.matrix.impl.simd :as simd]
            [clojure.core.matrix.impl.views :as views]
            [clojure.core.matrix.impl.adaptive :as adaptive]
            [clojure.core.matrix.impl.typed :as typed]
            [clojure.core.matrix.impl.fast-dispatch :as fast]
            [clojure.core.matrix :as m]))

(deftest test-simd-vectorization
  (testing "SIMD vectorized operations"
    (let [large-vec (double-array (range 100))
          result (simd/vectorized-abs large-vec)]
      (is (= (count result) 100))
      (is (every? #(>= % 0) result))))
  
  (testing "SIMD vs standard performance"
    (let [vec-data (range 1000)
          vec-array (double-array vec-data)]
      (time (dotimes [_ 1000] (simd/vectorized-sqrt vec-array)))
      (time (dotimes [_ 1000] (map #(Math/sqrt %) vec-data))))))

(deftest test-zero-copy-views
  (testing "Array view creation"
    (let [data (double-array (range 100))
          view (views/array-view data)]
      (is (= 100 (views/view-get view 99)))
      (is (views/contiguous? view))))
  
  (testing "Subview operations"
    (let [data (double-array (range 100))
          view (views/array-view data)
          subview (views/subview view 10 20)]
      (is (= 10 (count (.shape subview))))
      (is (= 10.0 (views/view-get subview 0)))))
  
  (testing "Zero-copy transpose"
    (let [matrix-data (double-array (range 16))
          view (views/array-view matrix-data 0 [4 4] [4 1])
          transposed (views/transpose-view view)]
      (is (= [4 4] (.shape transposed))))))

(deftest test-adaptive-selection
  (testing "Hardware detection"
    (let [capabilities (adaptive/detect-hardware-capabilities)]
      (is (contains? capabilities :processor-count))
      (is (contains? capabilities :simd-info))))
  
  (testing "Implementation selection"
    (let [small-matrix (enhanced/matrix-2d [[1 2] [3 4]])
          large-matrix (enhanced/random-matrix 100 100)]
      (is (some? small-matrix))
      (is (some? large-matrix)))))

(deftest test-typed-operations
  (testing "Shape validation"
    (let [matrix-2x2 (typed/typed-matrix 2 2 [[1 2] [3 4]])
          matrix-2x3 (typed/typed-matrix 2 3 [[1 2 3] [4 5 6]])]
      (is (= [2 2] (m/get-shape matrix-2x2)))
      (is (thrown? Exception (typed/typed-add matrix-2x2 matrix-2x3)))))
  
  (testing "Type preservation"
    (let [A (typed/typed-matrix 3 3 (repeat 3 (range 3)))
          B (typed/typed-matrix 3 3 (repeat 3 (range 3)))
          C (typed/typed-multiply A B)]
      (is (typed/typed-matrix? C))
      (is (= [3 3] (m/get-shape C))))))

(deftest test-fast-dispatch
  (testing "Fast array creation"
    (let [fast-array (fast/fast-double-array (range 10))]
      (is (instance? fast/IFastMatrix fast-array))
      (is (= 5.0 (.fastGet1D fast-array 5)))))
  
  (testing "Fast 2D operations"
    (let [fast-2d (fast/fast-2d-double-array [[1 2] [3 4]])]
      (is (instance? fast/IFastMatrix fast-2d))
      (is (= 4.0 (.fastGet2D fast-2d 1 1)))))
  
  (testing "Performance comparison"
    (let [data (double-array (range 1000))
          fast-array (fast/fast-double-array data)
          iterations 10000
          benchmark (fast/benchmark-dispatch-overhead fast-array :get-1d iterations)]
      (is (> (:speedup benchmark) 1.0)))))

(deftest test-enhanced-integration
  (testing "Enhanced matrix creation"
    (let [matrix (enhanced/matrix-2d [[1 2 3] [4 5 6]])]
      (is (some? matrix))
      (is (= [2 3] (m/get-shape matrix)))))
  
  (testing "Enhanced operations"
    (let [A (enhanced/matrix-2d [[1 2] [3 4]])
          B (enhanced/matrix-2d [[5 6] [7 8]])
          C (enhanced/multiply A B)]
      (is (= [2 2] (m/get-shape C)))))
  
  (testing "Performance info"
    (let [info (enhanced/performance-info)]
      (is (contains? info :simd))
      (is (contains? info :adaptive))
      (is (contains? info :fast-dispatch)))))

(deftest test-fluent-api
  (testing "Fluent operations"
    (let [A (enhanced/matrix-2d [[1 2] [3 4]])
          B (enhanced/matrix-2d [[2 0] [0 2]])
          result (-> A
                     (enhanced/chain-multiply B)
                     (enhanced/chain-scale 2.0)
                     (enhanced/materialize))]
      (is (some? result)))))

(deftest test-benchmarks
  (testing "Benchmark different operations"
    (let [size 50
          iterations 100]
      (doseq [op [:matrix-multiply :dot :element-map]]
        (let [benchmark (enhanced/benchmark op size iterations)]
          (is (contains? benchmark :speedup))
          (is (> (:enhanced-ops-per-sec benchmark) 0)))))))

(run-tests)