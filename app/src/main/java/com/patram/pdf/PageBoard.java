package com.patram.pdf;

import java.util.*;

/** Stable IDs are original page (or source) indices, independent of grid position. */
final class PageBoard {
    enum Mode { MERGE, ORGANIZE, SPLIT, EXTRACT, REMOVE }
    final Mode mode;
    final List<Integer> order = new ArrayList<>();
    private final LinkedHashSet<Integer> chosen = new LinkedHashSet<>();
    private final TreeSet<Integer> cuts = new TreeSet<>();

    PageBoard(Mode mode,int count,String range) {
        this.mode=mode;
        if (count<1) throw new IllegalArgumentException();
        for(int i=0;i<count;i++) order.add(i);
        if (mode==Mode.MERGE) return;
        if (range.trim().isEmpty()) return;
        var plan=PagePlan.parse(range,count,false,false);
        if (mode==Mode.SPLIT) {
            if (!plan.output().equals(order)) throw new IllegalArgumentException();
            for (var group:plan.groups()) {
                int last=group.get(group.size()-1);
                if (last<count-1) cuts.add(last);
            }
        } else {
            chosen.addAll(plan.output());
            if (mode==Mode.ORGANIZE) {
                order.removeAll(chosen);
                order.addAll(0,chosen);
            }
        }
    }
    // Store the inverse operation rather than copying thousands of page IDs per edit.
    private record Edit(int from,int to,int rank) {}
    private final ArrayDeque<Edit> past=new ArrayDeque<>(),future=new ArrayDeque<>();
    private int dragStart=-1,dragEnd;
    Runnable historyChanged=()->{};
    boolean canUndo() { return !past.isEmpty(); }
    boolean canRedo() { return !future.isEmpty(); }
    private void record(Edit edit) {
        past.push(edit);
        if(past.size()>50) past.removeLast();
        future.clear();
        historyChanged.run();
    }
    void drag(int from,int to) {
        if(dragStart<0) dragStart=from;
        dragEnd=to;
        order.add(to,order.remove(from));
    }
    void finishDrag() {
        if(dragStart>=0 && dragStart!=dragEnd) record(new Edit(dragStart,dragEnd,0));
        dragStart=-1;
    }
    void step(boolean undo) {
        var source=undo?past:future;
        if(source.isEmpty()) return;
        var edit=source.pop();
        if(edit.to>=0) {
            int from=undo?edit.to:edit.from;
            order.add(undo?edit.from:edit.to,order.remove(from));
        } else {
            int id=edit.from;
            Set<Integer> set=mode==Mode.SPLIT?cuts:chosen;
            if(!set.remove(id)) {
                if(mode==Mode.EXTRACT && edit.rank>0) {
                    var ids=new ArrayList<>(chosen);
                    ids.add(edit.rank-1,id);
                    chosen.clear();
                    chosen.addAll(ids);
                } else set.add(id);
            }
        }
        (undo?future:past).push(edit);
        historyChanged.run();
    }
    boolean draggable() { return mode==Mode.MERGE || mode==Mode.ORGANIZE; }
    void move(int from,int to) {
        if (!draggable() || from<0 || to<0 || from>=order.size() || to>=order.size())
            throw new IllegalArgumentException();
        if(from==to) return;
        order.add(to,order.remove(from));
        record(new Edit(from,to,0));
    }
    boolean marked(int id) { return mode==Mode.SPLIT ? cuts.contains(id) : chosen.contains(id); }
    int rank(int id) {
        int rank=0;
        for (int value:chosen) { rank++; if(value==id) return rank; }
        return 0;
    }
    void toggle(int id) {
        if (id<0 || id>=order.size() || mode==Mode.MERGE) return;
        if (mode==Mode.SPLIT && id==order.size()-1) return;
        Set<Integer> set=mode==Mode.SPLIT ? cuts : chosen;
        int index=mode==Mode.EXTRACT && chosen.contains(id)?rank(id):0;
        if (!set.remove(id)) set.add(id);
        record(new Edit(id,-1,index));
    }
    int count() {
        return switch(mode) {
            case MERGE -> order.size();
            case SPLIT -> cuts.size()+1;
            default -> chosen.size();
        };
    }
    boolean valid() {
        return count()>0 && (mode!=Mode.REMOVE || count()<order.size());
    }
    String range() {
        StringJoiner out=new StringJoiner(",");
        if (mode==Mode.SPLIT) {
            int start=0;
            for (int end:cuts) { out.add(group(start,end)); start=end+1; }
            out.add(group(start,order.size()-1));
        } else {
            int first=-1,last=-1;
            Iterable<Integer> sequence;
            if (mode==Mode.EXTRACT) sequence=chosen;
            else sequence=order;
            for (int id:sequence) {
                if (!chosen.contains(id)) continue;
                if (first<0 || id!=last+1) {
                    if (first>=0) out.add(group(first,last));
                    first=id;
                }
                last=id;
            }
            if (first>=0) out.add(group(first,last));
        }
        return out.toString();
    }
    private static String group(int start,int end) {
        return start==end ? String.valueOf(start+1) : (start+1)+"-"+(end+1);
    }
}
