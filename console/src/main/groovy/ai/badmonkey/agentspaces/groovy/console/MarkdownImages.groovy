/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import java.nio.file.*
import javax.imageio.ImageIO
/** Local raster resources only. No network requests or arbitrary HTML from Markdown. */
class MarkdownImages {
    static String image(String alt,String reference,Path base,boolean embed,Map budget){
        try{
            String name=reference.trim()
            if(name.startsWith('<')&&name.endsWith('>'))name=name.substring(1,name.length()-1)
            if(!name||name.startsWith('/')||name.startsWith('\\')||name==~ /(?i)^[a-z][a-z0-9+.-]*:.*/)throw new IOException('Use a relative image path')
            name=URLDecoder.decode(name.replace('+','%2B'),'UTF-8')
            Path relative=Path.of(name)
            if(relative.absolute)throw new IOException('Use a relative image path')
            Path file=(base?:Path.of(System.getProperty('user.dir'))).resolve(relative).normalize()
            long size=Files.size(file)
            if(size>8*1024*1024||size<1)throw new IOException('Image must be at most 8 MiB')
            String format;int width,height
            ImageIO.createImageInputStream(file.toFile()).withCloseable{input->
                def readers=ImageIO.getImageReaders(input)
                if(!readers.hasNext())throw new IOException('Unsupported raster image')
                def reader=readers.next()
                try{reader.input=input;format=reader.formatName.toLowerCase(Locale.ROOT);width=reader.getWidth(0);height=reader.getHeight(0)}finally{reader.dispose()}
            }
            if(!(format in ['png','jpeg','jpg','gif','bmp'])||width<1||height<1||(long)width*height>16000000)throw new IOException('Unsupported format or image exceeds 16 megapixels')
            String src=file.toUri().toASCIIString()
            if(embed){
                if((budget.bytes?:0)+size>32*1024*1024)throw new IOException('Markdown image export budget exceeded (32 MiB)')
                byte[] bytes=Files.readAllBytes(file);budget.bytes=(budget.bytes?:0)+bytes.length
                src='data:image/'+(format=='jpg'?'jpeg':format)+';base64,'+Base64.encoder.encodeToString(bytes)
            }
            int shown=Math.min(width,760),high=Math.max(1,(int)Math.round(height*shown/(double)width))
            '<img src="'+MarkdownView.escape(src)+'" alt="'+MarkdownView.escape(alt)+'" width="'+shown+'" height="'+high+'" style="max-width:100%;height:auto">'
        }catch(Exception e){'<span class="notice">[Image unavailable: '+MarkdownView.escape(alt)+' — '+MarkdownView.escape(e.message?:'cannot read image')+']</span>'}
    }
}
