package com.villaai.video;

import com.villaai.prompt.PromptTemplate;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Pattern;

/** 固定图幅的建筑方案图。只标注用户提供的外轮廓尺寸，不推断施工尺寸。 */
final class VillaIllustration {
    private static final Pattern SIZE = Pattern.compile("([0-9]+(?:[.][0-9]+)?) *[米mM]? *[×xX*乘] *([0-9]+(?:[.][0-9]+)?) *([米mM]*)");
    private static final Color PAPER = new Color(0xf9f8f3), INK = new Color(0x172e37), LIGHT = new Color(0xcad3ce),
            DIM = new Color(0x426b70), TINT = new Color(0xe2ebe7), RED = new Color(0xa64127);
    private static final String[] TAGS = {"FRONT ELEVATION", "GROUND FLOOR PLAN", "SECTION  A — A", "SIDE ELEVATION", "ROOF PLAN", "ENTRANCE DETAIL", "ZONING PLAN"};
    private static final String[] NOTES = {"开间关系   /   门窗布置   /   檐口轮廓", "入口位置   /   动静分区   /   家具布置", "楼层关系   /   室内净空   /   上下交通", "进深关系   /   侧窗位置   /   屋面轮廓", "屋面分区   /   屋脊方向   /   排水示意", "入户门厅   /   门扇开启   /   通行空间", "居住需求   /   空间分配   /   出入路径"};
    private final String name, household, region, font;
    private final boolean courtyard, twin, pitched, classic;
    private final int floors, bays;
    private String frontage = "面宽待定", depth = "进深待定";
    private double ratio = .8;
    private Graphics2D g;

    VillaIllustration(PromptTemplate template, Map<String,String> vars) {
        name = template.getName().split("·")[0].trim();
        household = vars.getOrDefault("户型", "");
        region = vars.getOrDefault("地区", "");
        String style = name + household + vars.getOrDefault("别墅风格", "");
        courtyard = style.contains("合院");
        twin = style.contains("双拼");
        classic = style.contains("欧") || style.contains("法式");
        pitched = !style.contains("现代") && !style.contains("露台");
        floors = style.matches(".*[四4]层.*") ? 4 : style.matches(".*[三3]层.*") ? 3 : style.matches(".*[一1]层.*") ? 1 : 2;
        var match = SIZE.matcher(vars.getOrDefault("尺寸", "").trim());
        int divisions = 3;
        if (match.matches()) {
            double w = Double.parseDouble(match.group(1)), d = Double.parseDouble(match.group(2));
            if (w > 0 && d > 0 && w <= 100 && d <= 100 && !match.group(3).equalsIgnoreCase("mm")) {
                frontage = match.group(1) + " m";
                depth = match.group(2) + " m";
                ratio = d/w;
                divisions = w < 9 ? 2 : w >= 13 ? 4 : 3;
            }
        }
        bays = twin ? 6 : courtyard ? 5 : divisions;
        font = System.getProperty("os.name").startsWith("Windows") ? "Microsoft YaHei" : "Noto Sans CJK SC";
    }

    void paint(Path file, int index, int count, int width) throws IOException {
        int view = index;
        var image = new BufferedImage(width, width*16/9, BufferedImage.TYPE_INT_RGB);
        g = image.createGraphics();
        try {
            g.scale(width/1080., width/1080.);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            fill(0,0,1080,1920,PAPER);
            box(44,47,992,1826,INK,3);
            box(56,59,968,1802,DIM,1);
            text("乡墅设计    /    建筑方案",96,142,34,500,INK,true);
            text("ARCHITECTURE     /     CONCEPT",96,188,21,540,DIM,false);
            text("A – 0"+(view+1),783,165,50,202,RED,true);
            line(56,232,1024,232,INK,3);
            text(name,90,346,65,894,INK,true);
            text((region.isBlank()?"乡村住宅":region)+"    /    "+floors+" 层    /    "+household,96,407,30,890,DIM,false);
            for(int x=106;x<=980;x+=32) for(int y=474;y<1210;y+=32) fill(x,y,2,2,LIGHT);
            if(view==0 || view==3) elevation(view==3);
            else if(view==2) section();
            else if(view==5) entrance();
            else plan(view);
            line(93,1268,986,1268,INK,2);
            text(ArchitecturalStyle.SHEETS.get(view),93,1340,47,440,INK,true);
            text(TAGS[view],563,1337,25,420,DIM,true);
            text(NOTES[view],96,1406,30,880,DIM,false);
            fill(56,1462,968,227,INK);
            line(56,1712,1024,1712,DIM,2);line(775,1712,775,1861,DIM,2);
            text("方案示意    /    非施工图",94,1777,31,636,RED,true);
            text("面宽  "+frontage+"      进深  "+depth,94,1826,26,640,INK,false);
            text("0"+(index+1)+"  /  0"+count,821,1805,34,172,INK,true);
        } finally { g.dispose(); }
        ImageIO.write(image,"png",file.toFile());
    }

    private void elevation(boolean side) {
        int n = side ? 3 : bays, w = side ? 624 : 744, x = (1080-w)/2, bay = w/n;
        int fh = Math.min(184,478/floors), y = 842+floors*fh/2, top = y-floors*fh;
        for(int i=0;i<=n;i++) axis(x+i*bay,top-108,y+122,i+1);
        hatch(x-36,y,w+72,20,11);line(x-62,y,x+w+62,y,INK,5);
        for(int f=0;f<floors;f++) {
            int base = y-f*fh;
            for(int c=0;c<n;c++) {
                boolean door = f==0 && !side && (twin ? c==1 || c==4 : c==n/2);
                int l=x+c*bay, a=Math.min(bay*3/5,fh*4/5), mid=l+bay/2;
                boolean balcony=f>0 && !side && (c==n/2 || (twin && (c==1||c==4)));
                int high = base-fh+24, low=door ? base-3 : balcony ? base-13 : base-32;
                box(mid-a/2,high,a,low-high,INK,3);
                box(mid-a/2+6,high+6,a-12,low-high-12,DIM,1.8);
                line(mid,high,mid,low,INK,2.5);
                line(mid-a/2,high+19,mid+a/2,high+19,DIM,2);
                if (door) {
                    for(int j=-1;j<=1;j+=2) line(mid+6*j,low-42,mid+6*j,low-24,INK,3);
                    for(int j=1;j<=3;j++) line(mid-a/2-j*7,base+j*6,mid+a/2+j*7,base+j*6,INK,2);
                } else {
                    line(mid-a/2+12,low-16,mid-10,high+27,LIGHT,1.5);
                    line(mid+12,low-16,mid+a/2-10,high+27,LIGHT,1.5);
                }
                if(classic) {box(l+6,base-fh+12,11,fh-12,DIM,2);line(mid-a/2-9,high-6,mid+a/2+9,high-6,INK,3);}
                if(balcony) {
                    for(int k=-a/2-10;k<a/2+14;k+=9)line(mid+k,base-40,mid+k,base-6,INK,1.7);
                    line(mid-a/2-12,base-40,mid+a/2+12,base-40,INK,3);
                }
            }
            box(x,base-fh,w,fh,INK,3);box(x-7,base-fh,w+14,9,INK,2);
            if (twin) line(540,base,540,base-fh,INK,6);
        }
        roof(x,top,w);
        horizontal(x,y+62,w,side ? depth : frontage);
    }

    private void roof(int x,int top,int w) {
        int rise = pitched ? 86 : 25;
        int offset = pitched ? 95 : 0;
        for(int i=0;i<rise;i+=7) {
            int left=x-17+offset*i/rise;
            line(left,top-i,1080-left,top-i,DIM,1.5);
        }
        line(x-17,top,x-17+offset,top-rise,INK,3);
        line(x+w+17,top,x+w+17-offset,top-rise,INK,3);
        line(x-17+offset,top-rise,x+w+17-offset,top-rise,INK,4);
        line(x-22,top,x+w+22,top,INK,5);
        if(pitched)for(int i=0;i<w-160;i+=18) line(x+80+i,top-rise,x+80+i,top,DIM,1);
    }

    private void section() {
        int fh=Math.min(193,470/floors), y=845+floors*fh/2, x=226,w=628;
        roof(x,y-floors*fh,w);
        for(int i=0;i<floors;i++) {
            int base=y-i*fh;
            for(int col:new int[]{x,x+227,x+w-184,x+w})fill(col-6,base-fh,12,fh,INK);
            fill(x,base-10,w,10,INK);
            if(i+1<floors) {
                for(int j=0;j<13;j++)box(x+239+j*15,base-10-(j+1)*fh/13,15,fh/13+1,INK,2);
                line(x+239,base-46,x+433,base-fh-46,DIM,3);
            }
            box(x+25,base-48,121,38,DIM,2);box(x+25,base-65,29,17,DIM,2);
            box(x+w-155,base-58,116,7,DIM,2);
            for(int dx:new int[]{-150,-48})line(x+w+dx,base-51,x+w+dx,base-9,DIM,3);
            line(x+w,base-9,x+w+114,base-9,DIM,1.5);text((i+1)+"F",x+w+32,base-22,23,68,RED,true);
        }
        hatch(143,y,794,32,11);line(126,y,954,y,INK,5);
        for(int dx:new int[]{x,x+227,x+w-184,x+w}) {fill(dx-6,y,12,67,INK); fill(dx-31,y+60,62,10,INK);}
        horizontal(x,y+108,w,frontage);
    }

    private void plan(int view) {
        int w = (int)Math.min(702,575 / Math.clamp(ratio,.5,1.65));
        int h = (int)(w*Math.clamp(ratio,.5,1.65)), x=540-w/2, y=855-h/2;
        fill(x,y,w,h,PAPER);
        horizontal(x,y-49,w,frontage);
        line(x-45,y,x-45,y+h,DIM,2);
        for(int yy : new int[]{y,y+h}) {line(x-61,yy,x-5,yy,DIM,1.5);line(x-52,yy+8,x-38,yy-8,INK,3);}
        var save = g.getTransform();g.translate(x-58,y+h/2+45);g.rotate(-Math.PI/2);
        text(depth,0,0,25,130,DIM,false);g.setTransform(save);
        if(view==4) {
            box(x,y,w,h,INK,4);box(x+14,y+14,w-28,h-28,DIM,2);
            int a = Math.min(w,h)/3;
            if(pitched) {
                for(int dx:new int[]{0,w}) for(int dy:new int[]{0,h})line(x+dx,y+dy,x+(dx==0?a:w-a),y+h/2,INK,3);
                line(x+a,y+h/2,x+w-a,y+h/2,INK,5);
                for(int i=23;i<h-15;i+=13)line(x+15,y+i,x+w-15,y+i,LIGHT,1.5);
            } else {box(x+w-126,y+44,87,116,INK,3);box(x+w-121,y+49,77,106,INK,1);}
            for(int dy:new int[]{-1,1}) arrow(540,y+h/2+dy*14,540,y+h/2+dy*(h/2-35));
            return;
        }
        int units = twin ? 2 : 1;
        for(int u=0;u<units;u++) {
            int l=x+u*w/units, span=w/units, half=span/2, mid=y+h/2;
            String[] rooms = {"卧室", "餐厨", floors==1?"卧室":"楼梯", courtyard?"院落":"客厅"};
            for(int i=0;i<4;i++) {
                int left=l+i%2*half, top=y+i/2*h/2;
                if(view==6)fill(left,top,half,h/2,i==3?new Color(0xeadacd):TINT);
                else if(i==0 || (i==2 && floors==1)) {
                    int bed=Math.min(106,half-44);
                    box(left+20,top+17,bed,75,DIM,2); box(left+26,top+23,bed-12,19,DIM,1.5);
                    line(left+20,top+49,left+20+bed,top+49,DIM,2);
                } else if(i==2) {
                    for(int k=0;k<10;k++)box(left+18+k*10,top+22,10,65,DIM,1.5);
                    arrow(left+25,top+55,left+107,top+55);
                } else if(i==1) {
                    box(left+14,top+17,half-29,28,DIM,2);box(left+half-58,top+22,30,17,DIM,1.4);
                    box(left+half/2-38,top+70,76,39,DIM,2);
                    for(int k:new int[]{-1,1})box(left+half/2+46*k-5,top+78,10,23,DIM,1.5);
                } else if(!courtyard) {
                    box(left+half-47,top+24,31,106,DIM,2);box(left+half-94,top+46,30,59,DIM,1.5);
                }
                int center=left+half/2;
                int labelY=top+(view==6?h/4:Math.min(h/2-32,h/4+44));
                fill(center-37,labelY-26,74,38,PAPER);text(rooms[i],center-28,labelY+2,26,65,INK,true);
            }
            box(l,y,span,h,INK,10);
            line(l+half,y,l+half,y+h,INK,6);
            line(l,mid,l+span,mid,INK,6);
            for(int r=0;r<2;r++) {
                int wx=l+r*half+half/2-38;
                for(int wy:new int[]{y,y+h}) {fill(wx,wy-6,76,12,PAPER);box(wx,wy-4,76,8,DIM,1.5);}
                int dx=l+half-54+r*63;
                fill(dx,mid-4,45,8,PAPER);line(dx,mid,dx,mid-45,INK,2);
                g.draw(new Arc2D.Double(dx-45,mid-45,90,90,0,90,Arc2D.OPEN));
            }
            int entry=l+half+half/2;
            fill(entry-35,y+h-7,70,14,PAPER);arrow(entry,y+h+48,entry,y+h+6);
            if(view==6) arrow(entry-38,y+h-36,entry-38,mid+24);
        }
    }

    private void entrance() {
        int x=239,y=650;
        hatch(x-8,y-24,620,28,10);box(x-8,y-24,620,28,INK,3);
        for(int dx:new int[]{x,x+544}) {box(dx,y,56,409,INK,4);box(dx-10,y+370,76,39,INK,4);}
        box(350,y+42,380,367,INK,7);box(364,y+56,352,353,INK,3);
        for(int k=0;k<8;k++)box(364+k*44,y+56,44,53,DIM,2);
        for(int dx:new int[]{364,540}) {
            box(dx,y+109,176,300,INK,4);box(dx+16,y+126,144,267,DIM,2);
            for(int j=0;j<10;j++) line(dx+24+j*14,y+132,dx+24+j*14,y+386,LIGHT,1.5);
        }
        for(int k=0;k<3;k++)box(225-k*26,y+409+k*24,630+k*52,24,INK,3);
        for(int dx:new int[]{521,559})fill(dx-4,y+220,8,84,INK);
        line(539,935,830,1122,RED,2);line(830,1122,948,1122,RED,2);text("双扇门示意",799,1162,23,183,RED,true);
        axis(540,527,1215,1);
    }

    private void arrow(int x,int y,int x2,int y2) {
        line(x,y,x2,y2,RED,3);
        double a=Math.atan2(y2-y,x2-x);
        for(double b:new double[]{a+.46,a-.46})line(x2,y2,x2-16*Math.cos(b),y2-16*Math.sin(b),RED,3);
    }
    private void horizontal(int x,int y,int w,String value) {
        line(x-12,y,x+w+12,y,DIM,1.5);
        for(int xx:new int[]{x,x+w}) {line(xx,y-12,xx,y+12,DIM,1.5);line(xx-7,y+7,xx+7,y-7,INK,3);}
        fill(x+w/2-74,y-20,148,39,PAPER);text(value,x+w/2-50,y+9,26,115,DIM,false);
    }
    private void axis(int x,int y,int end,int id) {
        g.setColor(DIM);g.setStroke(new BasicStroke(1,0,0,10,new float[]{21,6,4,6},0));g.drawLine(x,y,x,end-17);
        g.setStroke(new BasicStroke(2));g.drawOval(x-17,end-17,34,34);text(""+id,x-7,end+8,21,27,INK,false);
    }
    private void hatch(int x,int y,int w,int h,int step) {
        for(int i=0;i<w-h;i+=step)line(x+i,y+h,x+i+h,y,DIM,1.5);
    }
    private void text(String text,int x,int y,int size,int width,Color color,boolean bold) {
        String str = text.substring(0,Math.min(35,text.length()));
        Font f=new Font(font,bold?Font.BOLD:Font.PLAIN,size);
        int length=g.getFontMetrics(f).stringWidth(str);
        g.setFont(f.deriveFont((float)(size*Math.min(1.,(double)width/Math.max(1,length)))));
        g.setColor(color);g.drawString(str,x,y);
    }
    private void fill(int x,int y,int w,int h,Color c) {g.setColor(c);g.fillRect(x,y,w,h);}
    private void box(int x,int y,int w,int h,Color c,double stroke) {
        g.setColor(c);g.setStroke(new BasicStroke((float)stroke));g.drawRect(x,y,w,h);
    }
    private void line(double x,double y,double xx,double yy,Color c,double stroke) {
        g.setColor(c);g.setStroke(new BasicStroke((float)stroke));g.draw(new Line2D.Double(x,y,xx,yy));
    }
}
