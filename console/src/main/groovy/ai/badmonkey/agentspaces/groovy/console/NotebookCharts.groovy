/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import java.awt.*
import java.awt.geom.*
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import java.util.List

/** Validated data-only chart specs cross the worker boundary; Java2D renders offline. */
class NotebookCharts {
    static final List<String> KINDS=['line','bar','scatter','histogram','pie'].asImmutable()
    static Map plot(String kind,String title,List x,List y){
        validate([chartVersion:1,kind:kind,title:title,x:x,y:y])
    }
    static Map histogram(String title,List values,int bins=8){
        if(bins<1||bins>40||!values||values.size()>200)throw new IllegalArgumentException('Histogram needs 1–200 values and 1–40 bins')
        List<Double> numbers=values.collect{number(it)}
        double low=numbers.min(),high=numbers.max(),width=(high-low?:1d)/bins
        List counts=(0..<bins).collect{0}
        numbers.each{double value->int index=Math.min(bins-1,((value-low)/width) as int);counts[index]++}
        plot('histogram',title,(0..<bins).collect{String.format(Locale.ROOT,'%.1f',low+it*width)},counts)
    }
    static boolean isChart(Object value){value instanceof Map&&value.chartVersion==1&&value.kind in KINDS}
    static Map validate(Map raw){
        if(!(raw.kind in KINDS)||!(raw.x instanceof List)||!(raw.y instanceof List)||raw.x.size()!=raw.y.size()||raw.x.empty||raw.x.size()>200)throw new IllegalArgumentException('Chart needs matching x/y lists with 1–200 values')
        List y=raw.y.collect{number(it)}
        List x=raw.kind in ['line','scatter']?raw.x.collect{number(it)}:raw.x.collect{String.valueOf(it).take(40)}
        if(raw.kind=='pie'&&y.size()>16)throw new IllegalArgumentException('Pie charts support at most 16 categories')
        if(raw.kind=='pie'&&(y.any{it<0}||y.sum()<=0))throw new IllegalArgumentException('Pie values must be nonnegative with a positive total')
        Map spec=[chartVersion:1,kind:raw.kind,title:String.valueOf(raw.title?:'Chart').take(160),x:x,y:y]
        if(raw.yMin!=null)spec.yMin=number(raw.yMin)
        if(raw.yMax!=null)spec.yMax=number(raw.yMax)
        if(spec.yMin!=null&&spec.yMax!=null&&spec.yMin>=spec.yMax)throw new IllegalArgumentException('Chart yMax must exceed yMin')
        if(raw.yAxisTitle!=null)spec.yAxisTitle=String.valueOf(raw.yAxisTitle).take(80)
        spec
    }
    private static double number(Object value){
        if(!(value instanceof Number)||!Double.isFinite(value.doubleValue()))throw new IllegalArgumentException('Chart values must be finite numbers')
        value.doubleValue()
    }
    static byte[] png(Map raw){
        Map spec=validate(raw)
        if(raw.renderer=='xchart'){
            if(spec.kind!='bar')throw new IllegalArgumentException('The XChart adapter currently supports category bar charts')
            def chart=new org.knowm.xchart.CategoryChartBuilder().width(760).height(440).title(spec.title as String).xAxisTitle('Category').yAxisTitle(spec.yAxisTitle?:'Value').build()
            chart.styler.legendVisible=false
            chart.styler.availableSpaceFill=0.6d
            chart.styler.setYAxisMin((spec.yMin!=null?spec.yMin:0d) as Double)
            if(spec.yMax!=null)chart.styler.setYAxisMax(spec.yMax as Double)
            chart.addSeries('Readiness',spec.x,spec.y)
            return org.knowm.xchart.BitmapEncoder.getBitmapBytes(chart,org.knowm.xchart.BitmapEncoder.BitmapFormat.PNG)
        }
        BufferedImage image=new BufferedImage(760,440,BufferedImage.TYPE_INT_RGB)
        Graphics2D g=image.createGraphics()
        try{
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON)
            g.color=Color.WHITE;g.fillRect(0,0,760,440);g.color=NotebookTheme.INK;g.font=new Font(Font.SANS_SERIF,Font.BOLD,19);g.drawString(spec.title as String,28,34)
            List<Color> colors=[new Color(0x285a43),new Color(0x5e67a8),new Color(0xd49b34),new Color(0x39a9a0),new Color(0xbc6682)]
            g.font=new Font(Font.SANS_SERIF,Font.PLAIN,12)
            if(spec.kind=='pie'){
                double total=spec.y.sum(),angle=0
                spec.y.eachWithIndex{v,i->double arc=v/total*360;g.color=colors[i%colors.size()];g.fill(new Arc2D.Double(60,70,300,300,angle,arc,Arc2D.PIE));angle+=arc
                    if(i<16){g.fillRect(410,75+i*20,12,12);g.color=NotebookTheme.INK;g.drawString(spec.x[i].toString().take(20)+' '+String.format(Locale.ROOT,'%.1f%%',100*v/total),430,86+i*20)}}
            }else{
                int left=70,top=65,w=650,h=300,n=spec.y.size()
                double ymin=spec.yMin!=null?spec.yMin:Math.min(0d,spec.y.min() as double),ymax=spec.yMax!=null?spec.yMax:Math.max(0d,spec.y.max() as double);if(ymin==ymax)ymax=ymin+1d
                def py={double value->top+h-(value-ymin)/(ymax-ymin)*h}
                g.font=new Font(Font.SANS_SERIF,Font.PLAIN,11)
                (0..5).each{i->double value=ymin+(ymax-ymin)*i/5;int yy=py(value) as int;g.color=NotebookTheme.LINE;g.drawLine(left,yy,left+w,yy);g.color=NotebookTheme.MUTED;g.drawString(String.format(Locale.ROOT,'%.2f',value),8,yy+4)}
                g.color=NotebookTheme.INK;g.drawLine(left,top,left,top+h);g.drawLine(left,py(0d) as int,left+w,py(0d) as int)
                if(spec.kind in ['bar','histogram']){
                    double step=w/(double)n
                    spec.y.eachWithIndex{v,i->double yy=py(v as double),zero=py(0d);g.color=colors[0];g.fill(new Rectangle2D.Double(left+i*step+step*0.12,Math.min(yy,zero),Math.max(1,step*0.76),Math.max(1,Math.abs(zero-yy))))
                        if(i%Math.max(1,Math.ceil(n/10d) as int)==0){g.color=NotebookTheme.MUTED;g.drawString(spec.x[i].toString().take(10),(left+i*step) as int,top+h+24)}}
                }else{
                    double xmin=spec.x.min(),xmax=spec.x.max();if(xmin==xmax)xmax=xmin+1d
                    def px={double value->left+(value-xmin)/(xmax-xmin)*w};def path=new Path2D.Double()
                    spec.x.eachWithIndex{v,i->double xx=px(v as double),yy=py(spec.y[i] as double);if(i==0)path.moveTo(xx,yy);else path.lineTo(xx,yy);g.color=colors[0];g.fill(new Ellipse2D.Double(xx-3,yy-3,6,6))}
                    if(spec.kind=='line'){g.stroke=new BasicStroke(2f);g.draw(path)}
                    (0..5).each{i->double value=xmin+(xmax-xmin)*i/5;g.color=NotebookTheme.MUTED;g.drawString(String.format(Locale.ROOT,'%.1f',value),(px(value) as int)-10,top+h+24)}
                }
                g.color=NotebookTheme.MUTED;g.drawString(spec.kind+' · '+n+' observations',left,420)
            }
        }finally{g.dispose()}
        def bytes=new ByteArrayOutputStream();ImageIO.write(image,'png',bytes);bytes.toByteArray()
    }
    static String html(Map spec){'<figure><img alt="'+MarkdownView.escape(spec.title as String)+'" style="max-width:100%;height:auto" src="data:image/png;base64,'+Base64.encoder.encodeToString(png(spec))+'"><figcaption>'+MarkdownView.escape(spec.title as String)+'</figcaption></figure>'}
}
