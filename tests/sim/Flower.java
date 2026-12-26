package tests.sim;

import org.firstinspires.ftc.teamcode.rules.BioBuzz;
import org.firstinspires.ftc.teamcode.rules.BioBuzz.Element;
import static tests.sim.Arena.*;

/** Simplified single stack at rest. Actual offset balls, tilted stacks and rings need observation. */
final class Flower {
    static final double MIDDLE=10.1, TOP=54.6;
    final int index;
    final Piece[] pieces=new Piece[9];
    int size;
    double height;
    Flower(int index) { this.index=index; }
    boolean room() { return size<pieces.length && height<TOP; }
    void add(Piece b) {
        check(room(),"flower full");
        pieces[size++]=b; align();
    }
    Piece bottom() {
        if (size==0 || pieces[0].type!=Element.POLLEN) return null;
        return pieces[0];
    }
    Piece remove(int ms) {
        Piece b=bottom();
        check(b!=null && BioBuzz.flowerInteraction(b.type,BioBuzz.Move.REMOVE_BOTTOM,ms),"bottom");
        System.arraycopy(pieces,1,pieces,0,--size);
        pieces[size]=null; align();
        return b;
    }
    private void align() {
        height=0;
        for (int i=0;i<size;i++) {
            Piece b=pieces[i];
            b.set(Piece.Place.FLOWER,index,FX[index],FY[index],height+b.r);
            b.layer=i;
            height+=2*b.r;
        }
    }
    boolean scores(Piece b) { return b.z+b.r>MIDDLE && b.z-b.r<TOP; }
    Element[] scoring() {
        int total=0;
        for (int i=0;i<size;i++) if (scores(pieces[i])) total++;
        Element[] elements=new Element[total];
        int j=0;
        for (int i=0;i<size;i++) if (scores(pieces[i])) elements[j++]=pieces[i].type;
        return elements;
    }
}
