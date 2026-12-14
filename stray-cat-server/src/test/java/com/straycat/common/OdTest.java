package com.straycat.common;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class OdTest {
    @Test
    void testDemo(){
        int[] array = new int[]{1,2,3,4,5,6,7,8};
        assertEquals(5, getSplitCount(array,10));
    }

    @Test
    void testPipeline(){
        int[] w = {0, 3, 2, 4, 1, 5};
        int[][] deps = {{}, {}, {1}, {}, {2, 3}, {4}};
        assertEquals(15, getPipelineTotalTime(5, 1, w, deps));
    }

    @Test
    void testPipelineParallel(){
        int[] w = {0, 3, 2, 4};
        int[][] deps = {{}, {}, {}, {}};
        assertEquals(5, getPipelineTotalTime(3, 2, w, deps));
    }

    @Test
    void testPipelineCycle(){
        int[] w = {0, 1, 1};
        int[][] deps = {{}, {2}, {1}};
        assertEquals(0, getPipelineTotalTime(2, 2, w, deps));
    }

    @Test
    void testAssignPRs(){
        int[][] prs = {{100, 503}, {102, 318}, {88, 200}};
        int[] experts = {8, 5};
        assertEquals("[[5, 100], [8, 88, 102]]",
                Arrays.deepToString(assignPRs(prs, experts)));
    }

    @Test
    void testAssignPRsTie(){
        int[][] prs = {{1, 4}, {2, 4}, {3, 2}};
        int[] experts = {2, 1};
        assertEquals("[[1, 1, 3], [2, 2]]",
                Arrays.deepToString(assignPRs(prs, experts)));
    }

    public int getSplitCount(int[] arr, int limit) {
        if (arr == null || arr.length <= 1) {
            return 0;
        }
        return split(arr, 0, arr.length, limit);
    }

    private int split(int[] arr, int from, int to, int limit) {
        int len = to - from;
        if (len <= 1) {
            return 0;
        }

        long sum = 0;
        for (int i = from; i < to; i++) {
            sum += arr[i];
        }
        if (sum < limit) {
            return 0;
        }

        int mid = from + len / 2;
        return 1
                + split(arr, from, mid, limit)
                + split(arr, mid, to, limit);
    }

    public int getPipelineTotalTime(int n, int k, int[] w, int[][] deps) {
        if (k <= 0 || k > n || w == null || deps == null
                || w.length <= n || deps.length <= n) {
            return 0;
        }

        List<List<Integer>> successors = new ArrayList<>(n + 1);
        int[] indegree = new int[n + 1];
        for (int i = 0; i <= n; i++) {
            successors.add(new ArrayList<>());
        }

        for (int i = 1; i <= n; i++) {
            int[] pre = deps[i];
            if (pre == null) {
                return 0;
            }
            indegree[i] = pre.length;
            for (int d : pre) {
                if (d < 1 || d > n) {
                    return 0;
                }
                successors.get(d).add(i);
            }
        }

        PriorityQueue<Integer> ready = new PriorityQueue<>(
                Comparator.<Integer>comparingInt(id -> w[id]).reversed()
                        .thenComparingInt(id -> id)
        );
        for (int i = 1; i <= n; i++) {
            if (indegree[i] == 0) {
                ready.offer(i);
            }
        }

        PriorityQueue<Finish> running = new PriorityQueue<>(
                Comparator.comparingLong(Finish::time)
                        .thenComparingInt(Finish::id)
        );

        long now = 0;
        int runningCount = 0;
        int completed = 0;

        while (completed < n) {
            while (runningCount < k && !ready.isEmpty()) {
                int id = ready.poll();
                running.offer(new Finish(now + w[id], id));
                runningCount++;
            }

            if (running.isEmpty()) {
                return 0;
            }

            long next = running.peek().time();
            List<Integer> finished = new ArrayList<>();
            while (!running.isEmpty() && running.peek().time == next) {
                Finish f = running.poll();
                runningCount--;
                completed++;
                finished.add(f.id());
            }

            now = next;
            for (int id : finished) {
                for (int succ : successors.get(id)) {
                    if (--indegree[succ] == 0) {
                        ready.offer(succ);
                    }
                }
            }
        }
        return (int) now;
    }

    public int[][] assignPRs(int[][] prs, int[] experts) {
        if (prs == null || experts == null || prs.length == 0 || experts.length == 0) {
            return new int[0][];
        }

        PriorityQueue<int[]> queue = new PriorityQueue<>((a, b) -> {
            if (a[1] != b[1]) {
                return Integer.compare(b[1], a[1]);
            }
            return Integer.compare(a[0], b[0]);
        });
        for (int[] pr : prs) {
            if (pr == null || pr.length < 2) {
                return new int[0][];
            }
            queue.offer(pr);
        }

        int[] sortedExperts = experts.clone();
        Arrays.sort(sortedExperts);

        long[] load = new long[sortedExperts.length];
        List<Integer>[] assigned = new List[sortedExperts.length];
        for (int i = 0; i < assigned.length; i++) {
            assigned[i] = new ArrayList<>();
        }

        while (!queue.isEmpty()) {
            int[] pr = queue.poll();
            int minIndex = 0;
            for (int i = 1; i < load.length; i++) {
                if (load[i] < load[minIndex]) {
                    minIndex = i;
                }
            }
            load[minIndex] += pr[1];
            assigned[minIndex].add(pr[0]);
        }

        int[][] result = new int[sortedExperts.length][];
        for (int i = 0; i < sortedExperts.length; i++) {
            assigned[i].sort(Integer::compareTo);
            int[] row = new int[assigned[i].size() + 1];
            row[0] = sortedExperts[i];
            for (int j = 0; j < assigned[i].size(); j++) {
                row[j + 1] = assigned[i].get(j);
            }
            result[i] = row;
        }
        return result;
    }

    private record Finish(long time, int id) {
    }
}
