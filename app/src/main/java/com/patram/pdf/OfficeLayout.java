package com.patram.pdf;

import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;
import java.io.IOException;
import java.util.*;

/** Coordinates in displayed points. Infer table columns across adjacent rows, including gaps. */
final class OfficeLayout extends PDFTextStripper {
    record Cell(float x,float end,String text,float size,boolean bold,boolean italic) {}
    record Row(float y,List<Cell> cells) {}
    record Block(List<Row> rows,List<Float> columns) {
        boolean table() { return columns.size()>1; }
        List<Cell> aligned(Row row) {
            if (!table()) return row.cells();
            List<Cell> result=new ArrayList<>(Collections.nCopies(columns.size(),null));
            int next=0;
            for (int i=0;i<row.cells().size();i++) {
                Cell cell=row.cells().get(i);
                int last=columns.size()-(row.cells().size()-i);
                while (next<last && Math.abs(columns.get(next+1)-cell.x())<Math.abs(columns.get(next)-cell.x())) next++;
                result.set(next++,cell);
            }
            return result;
        }
    }

    private final List<Row> rows=new ArrayList<>();
    private final List<Cell> cells=new ArrayList<>();
    private final StringBuilder word=new StringBuilder();
    private float first,end,baseline,size,space;
    private boolean bold,italic;
    OfficeLayout() throws IOException { setSortByPosition(true); }

    @Override protected void writeString(String ignored,List<TextPosition> positions) {
        for(TextPosition p:positions) {
            String text=p.getUnicode();
            if (text==null || text.trim().isEmpty()) continue;
            float x=p.getXDirAdj(),y=p.getYDirAdj(),gap=x-end;
            if (word.length()>0 && Math.abs(y-baseline)>Math.max(3,size*.55f)) finishRow();
            if (word.length()>0 && gap>=Math.max(7,space*2.4f)) finishCell();
            if (word.length()==0) {
                first=x; baseline=y; size=Math.max(5,Math.min(96,p.getFontSizeInPt()));
                String font=String.valueOf(p.getFont().getName()).toLowerCase(Locale.ROOT);
                bold=font.contains("bold")||font.contains("black");
                italic=font.contains("italic")||font.contains("oblique");
            } else if (gap>Math.max(.7f,space*.45f)) word.append(' ');
            word.append(text);
            end=x+p.getWidthDirAdj();
            space=Math.max(2,p.getWidthOfSpace());
        }
    }
    @Override protected void writeLineSeparator() { finishRow(); }
    private void finishCell() {
        if (word.length()==0) return;
        cells.add(new Cell(first,end,word.toString(),size,bold,italic));
        word.setLength(0);
    }
    private void finishRow() {
        finishCell();
        if (cells.isEmpty()) return;
        rows.add(new Row(baseline,new ArrayList<>(cells)));
        cells.clear();
    }
    List<Block> take() {
        finishRow();
        // PDFBox sometimes reports separately drawn cells at the same baseline as separate lines.
        rows.sort(Comparator.comparingDouble(Row::y));
        List<Row> merged=new ArrayList<>();
        for (Row row:rows) {
            Row previous=merged.isEmpty()?null:merged.get(merged.size()-1);
            if (previous!=null && Math.abs(row.y()-previous.y())<2.5f) {
                previous.cells().addAll(row.cells());
                previous.cells().sort(Comparator.comparingDouble(Cell::x));
            } else merged.add(row);
        }
        rows.clear();
        return blocks(merged);
    }

    static List<Block> blocks(List<Row> rows) {
        List<Block> result=new ArrayList<>();
        for (int i=0;i<rows.size();) {
            Row row=rows.get(i);
            if(row.cells().size()<2) {
                result.add(new Block(List.of(row),List.of()));
                i++;
                continue;
            }
            int j=i+1;
            Row widest=row;
            while (j<rows.size()) {
                Row next=rows.get(j);
                if (next.y()-rows.get(j-1).y()>Math.max(38,row.cells().get(0).size()*3)) break;
                if (next.cells().size()==1 && (j+1>=rows.size() || rows.get(j+1).cells().size()<2)) break;
                if (next.cells().size()>widest.cells().size()) widest=next;
                j++;
            }
            List<Float> anchors=new ArrayList<>();
            List<Cell> widestCells=widest.cells();
            for (Cell c:widestCells) anchors.add(c.x());
            // Detect additional columns if no one row contains all the values.
            for (int k=i;k<j;k++) for(Cell c:rows.get(k).cells()) {
                boolean matched=false;
                for (Cell ref:widest.cells()) {
                    if (Math.abs(c.x()-ref.x())<12 || Math.abs(c.end()-ref.end())<8 ||
                            c.x()>=ref.x() && c.x()<=ref.end()+4) {matched=true;break;}
                }
                if (!matched && rows.get(k)!=widest && (rows.get(k).cells().size()<widest.cells().size() ||
                        rows.get(k).cells().stream().anyMatch(other -> widestCells.stream().anyMatch(ref -> Math.abs(other.x()-ref.x())<12)))
                        && anchors.stream().noneMatch(x->Math.abs(x-c.x())<12)) anchors.add(c.x());
            }
            Collections.sort(anchors);
            result.add(new Block(new ArrayList<>(rows.subList(i,j)),anchors));
            i=j;
        }
        return result;
    }
}
