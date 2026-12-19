package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class CardPreviewTest {
    private final CardPull pull=new CardPull();
    private final CardPreview view=new CardPreview();
    private void start(float x,float y) {
        pull.begin(1920,1200,1.75f,x,y,x-1315,y-294);
        assertTrue(view.begin(pull,1.75f,999,96,633,396,x,y));
    }
    private void go(float x,float y) {
        pull.move(x,y,0,0);
        view.project(pull,x,y);
    }
    private float visibleLeft() { return view.x+view.width*view.zoom*view.crop.inset; }
    private float visibleRight() { return view.x+view.width*view.zoom*(1-view.crop.inset); }
    private float visibleHeight() { return view.height*view.zoom*(1-view.crop.trim); }
    @Test public void heldClippedCornerUsesOriginalContactUntilThereIsNoSpace() {
        start(1315,294);
        go(1842,82);
        assertEquals(1,pull.corner);
        assertEquals(1920,visibleRight(),.01);
        assertEquals(718*276.51f/888,visibleRight()-visibleLeft(),.01);
        assertEquals(0,view.y,.01);
        assertEquals(276.51f,view.height*view.zoom,.01);
        go(1918,2);
        assertEquals(1920,visibleRight(),.01);
        assertEquals(0,view.y,.01);
    }
    @Test public void upperRightGripDoesNotSlideDownToLandingMargin() {
        start(1540,160);
        go(1750,70);
        assertEquals(1,pull.corner);
        assertEquals(1750,visibleLeft()+view.crop.width*541/633,.001);
        assertEquals(70,view.y+visibleHeight()*64/396,.001);
        go(170,70);
        assertEquals(0,pull.corner);
        assertEquals(0,visibleLeft(),.001);
        assertEquals(70,view.y+visibleHeight()*64/396,.001);
    }
    @Test public void reverseDoesNotLeaveResidualSideOrZoom() {
        start(1315,294);
        go(1842,82);
        go(78,82);
        assertEquals(0,pull.corner);
        assertEquals(0,visibleLeft(),.01);
        assertEquals(0,view.y,.01);
        go(1315,294);
        assertFalse(pull.inside);
        assertEquals(999,view.x,.01); assertEquals(96,view.y,.01);
        assertEquals(1,view.zoom,0);
    }
    @Test public void ordinaryDropKeepsOffCenterPress() {
        start(1200,270);
        go(810,660);
        assertTrue(pull.inside);
        assertEquals(-1,pull.corner);
        assertEquals(810,view.x+201*view.zoom,.01);
        assertEquals(660,view.y+174*view.zoom,.01);
    }
    @Test public void portraitThumbScalesDownIntoBothCorners() {
        pull.begin(1200,1920,1.75f,580,900,-20,-60);
        assertTrue(view.begin(pull,1.75f,200,320,800,1280,580,900));
        go(35,120);
        assertEquals(0,view.x,.01);
        assertEquals(276.51f,visibleHeight(),.01);
        assertEquals(718*276.51f/1033,visibleRight()-visibleLeft(),.01);
        go(1175,30);
        assertEquals(1200,view.x+view.width*view.zoom,.01);
        assertEquals(0,view.y,.01);
    }
    @Test public void partlyPagedTileDoesNotJumpWhenHoldStarts() {
        pull.begin(1920,1200,1.75f,1650,294,-163,0);
        assertTrue(view.begin(pull,1.75f,1498,96,633,396,1650,294));
        go(1650,294);
        assertEquals(1498,view.x,.001);
        assertEquals(0,view.dx,.001);
        go(1842,82);
        assertEquals(1920,visibleRight(),.01);
        go(1650,294);
        assertEquals(1498,view.x,.001);
        assertFalse(pull.inside);
    }
    @Test public void shortDragBetweenBoundaryAndCornerDoesNotRestartAtFullSize() {
        start(1315,294);
        go(1842,114);
        float before=view.zoom;
        go(1842,111);
        assertEquals(1,pull.corner);
        assertEquals(before,view.zoom,.0001);
        assertEquals(view.zoom,view.scale(1),.0001);
        assertEquals(1,view.scale(0),0);
    }
    @Test public void animatedReturnUsesSameRectAsHostCard() {
        start(1170,259);
        go(1842,82);
        pull.place(view.zoom,1842-1170+view.dx,82-259+view.dy);
        for (int i=0;i<=100;i++) {
            float f=i/100f;
            assertEquals(1315+(999-1315)*view.scale(f)+pull.tx*f,view.screenX(f),.01f);
            assertEquals(294+(96-294)*view.scale(f)+pull.ty*f,view.screenY(f),.01f);
        }
    }
    @Test public void guardsRecycledOrInvalidThumbnail() {
        start(1315,294);
        assertFalse(view.begin(pull,1.75f,999,96,633,396,210,275));
        assertFalse(view.begin(pull,1.75f,999,96,0,396,999,275));
        assertFalse(view.begin(pull,1.75f,999,96,633,Float.NaN,1300,275));
    }
    @Test public void contactAndParentInverseSurviveFastChangesInDirection() {
        Random random=new Random(210);
        for (int i=0;i<20000;i++) {
            float downX=999+633*random.nextFloat(),downY=96+396*random.nextFloat();
            start(downX,downY);
            float x=1919*random.nextFloat(),y=1199*random.nextFloat();
            go(x,y);
            float contactX=x-(downX-999)/633*view.crop.width;
            float contactY=y-(downY-96)/396*view.crop.height;
            if (contactX>=0 && contactX+view.crop.width<=1920)
                assertEquals(contactX,visibleLeft(),.001f);
            if (contactY>=0 && contactY+view.crop.height<=1200)
                assertEquals(contactY,view.y,.001f);
            float parent=.36f+random.nextFloat();
            pull.place(view.zoom,(x-downX+view.dx)/parent,(y-downY+view.dy)/parent);
            assertTrue(visibleLeft()<=x+.001 && view.y<=y+.001 &&
                    visibleRight()+.001>=x && view.y+visibleHeight()+.001>=y);
            float px=1315+(999-1315)*view.zoom+parent*pull.tx+
                    (1-parent)*(1-view.zoom)*(downX-1315);
            assertEquals(px,view.x,.002f);
        }
    }
}
