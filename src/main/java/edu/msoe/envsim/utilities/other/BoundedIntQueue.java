package edu.msoe.envsim.utilities.other;

public class BoundedIntQueue implements BoundedQueue {
    private final BoundedDoubleQueue q;

    public BoundedIntQueue(int capacity) {
        q = new BoundedDoubleQueue(capacity);
    }

    public void push(int value) {
        q.push(value);
    }

    public int pop() {
        return (int) q.pop();
    }

    public int peek() {
        return (int) q.peek();
    }

    public int mostRecent() {
        return (int) q.mostRecent();
    }

    public int size() {
        return q.size();
    }

    public boolean isEmpty() {
        return q.isEmpty();
    }

    public boolean isFull() {
        return q.isFull();
    }

    @Override
    public void clear() {
        q.clear();
    }

    @Override
    public boolean isStable(double maxRelativeStdDev, double maxRelativeSlope) {
        return q.isStable(maxRelativeStdDev, maxRelativeSlope);
    }
}



