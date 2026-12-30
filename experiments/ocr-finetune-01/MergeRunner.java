import java.io.*;
import java.util.*;
import com.justcolaboy.boardnote.data.*;

class MergeRunner {
    public static void main(String[] args) throws Exception {
        var reader = new BufferedReader(new InputStreamReader(System.in));
        var boxes = new ArrayList<LineFragment>();
        for (String line; (line = reader.readLine()) != null; ) {
            if (line.isBlank()) continue;
            String[] tokens = line.trim().split("\\s+");
            var pts = new ArrayList<LinePoint>();
            for (int i = 0; i < tokens.length; i += 2) {
                pts.add(new LinePoint(Double.parseDouble(tokens[i]), Double.parseDouble(tokens[i+1])));
            }
            boxes.add(new LineFragment(pts));
        }
        for (LineFragment box : OcrLineMergeKt.mergeLineFragments(boxes)) {
            for (LinePoint p : box.getPoints()) System.out.print(p.getX() + " " + p.getY() + " ");
            System.out.println();
        }
    }
}
