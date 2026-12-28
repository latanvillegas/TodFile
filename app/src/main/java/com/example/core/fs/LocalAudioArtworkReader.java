package com.example.core.fs;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Read-only, bounded extraction of real embedded album pictures from local audio.
 * The platform retriever remains a fallback; no decoder, audio payload or network
 * is needed here. All offsets are checked before allocation/read; large media
 * payloads are skipped with positional reads. Caller owns the channel.
 */
public final class LocalAudioArtworkReader {
    private LocalAudioArtworkReader() {}

    private static final int MAX_IMAGE = 12 * 1024 * 1024;
    private static final int MAX_TAG = 16 * 1024 * 1024;
    private static final int MAX_STRUCTURES = 4096;
    private static final long MAX_READ_BYTES = 24L * 1024 * 1024;
    private static final String[] VARIANT_EXTENSIONS =
        {"mp3", "flac", "m4a", "wav", "ogg", "opus", "aac", "wma", "aiff", "m4b"};
    private static final Pattern AUDIO_EXPORT_SUFFIX = Pattern.compile(
        "(?i)(?:[\\s_-]*audio)+$"
    );
    private static final Pattern TAKE_QUALIFIER_SUFFIX = Pattern.compile(
        "(?iu)(?:\\s*[\\(\\[]" +
        "(?:version\\s*\\d+|versi[oó]n\\s*\\d+|take\\s*\\d+|toma\\s*\\d+|" +
        "instrumental|studio\\s*mix|remix|acoustic|ac[uú]stico|live|en\\s*vivo|master|demo)" +
        "[\\)\\]]|\\s*_(?:studio\\s*mix|instrumental|remix)_?)+$"
    );

    public static byte[] read(File file, Runnable checkActive) {
        if (file == null || !file.isFile()) return null;
        try (FileInputStream input = new FileInputStream(file)) {
            return read(input.getChannel(), 0, -1, checkActive);
        } catch (IOException | SecurityException ignored) {
            return null;
        }
    }

    /**
     * Strips explicit audio-export or studio take qualifiers (e.g. "_Audio", "(Version 2)",
     * "(Take 2)", "(Instrumental)") without stripping plain track numbers like "Song 2".
     */
    public static String stripTrackVariantQualifiers(String rawStem) {
        if (rawStem == null) return "";
        String cur = rawStem.trim();
        for (int pass = 0; pass < 3; pass++) {
            String next = AUDIO_EXPORT_SUFFIX.matcher(cur).replaceFirst("").trim();
            next = TAKE_QUALIFIER_SUFFIX.matcher(next).replaceFirst("").trim();
            while (next.endsWith("_") || next.endsWith("-")) {
                next = next.substring(0, next.length() - 1).trim();
            }
            if (next.equals(cur) || next.length() < 3) break;
            cur = next;
        }
        return cur;
    }

    /**
     * When an alternate encoding or base master of the very same named track is stored
     * in the same directory, use its real embedded picture only if unambiguous.
     * Never search unrelated tracks, directory trees or arbitrary images.
     */
    public static byte[] readMatchingVariant(File file, Runnable checkActive) {
        if (file == null || file.getParentFile() == null) return null;
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        if (dot <= 0) return null;
        String stem = name.substring(0, dot);
        try {
            File source = file.getCanonicalFile();
            File parent = file.getParentFile().getCanonicalFile();
            VariantResult exact = probeStemVariants(parent, source, stem, checkActive);
            if (exact.conflicted || exact.artwork != null) {
                return exact.artwork;
            }
            String stripped = stripTrackVariantQualifiers(stem);
            if (!stripped.isEmpty() && !stripped.equalsIgnoreCase(stem)) {
                VariantResult base = probeStemVariants(parent, source, stripped, checkActive);
                if (!base.conflicted) return base.artwork;
            }
            return null;
        } catch (IOException | SecurityException ignored) {
            return null;
        }
    }

    private static final class VariantResult {
        final byte[] artwork;
        final boolean conflicted;
        VariantResult(byte[] artwork, boolean conflicted) {
            this.artwork = artwork;
            this.conflicted = conflicted;
        }
    }

    private static VariantResult probeStemVariants(
        File parent,
        File source,
        String stem,
        Runnable checkActive
    ) throws IOException {
        Set<File> seen = new HashSet<>();
        seen.add(source);
        byte[] best = null;
        int candidates = 0;
        for (String ext : VARIANT_EXTENSIONS) {
            for (String suffix : new String[]{ext, ext.toUpperCase(Locale.ROOT)}) {
                if (checkActive != null) checkActive.run();
                File next = new File(parent, stem + "." + suffix);
                if (!next.isFile()) continue;
                File canonical = next.getCanonicalFile();
                if (!parent.equals(canonical.getParentFile()) || !seen.add(canonical)) continue;
                // Bound actual file reads, even in folders with many encodings.
                if (++candidates > 6) return new VariantResult(null, true);
                byte[] art = read(canonical, checkActive);
                if (art == null) continue;
                if (best != null && !Arrays.equals(best, art)) return new VariantResult(null, true);
                best = art;
            }
        }
        return new VariantResult(best, false);
    }

    /** length -1 means the remainder of a seekable file, not an unbounded stream. */
    public static byte[] read(FileChannel channel, long offset, long length, Runnable checkActive) {
        try {
            long size = channel.size();
            if (offset < 0 || offset > size || length < -1) return null;
            long available = size - offset;
            if (length >= 0 && length > available) return null;
            Source s = new Source(channel, offset, length < 0 ? available : length, checkActive);
            Picture picture = extract(s);
            return picture == null ? null : picture.bytes;
        } catch (IOException | IllegalArgumentException | SecurityException ignored) {
            // Malformed, inaccessible or non-seekable media should simply miss.
            return null;
        }
    }

    private static final class Source {
        final FileChannel channel;
        final long offset, length;
        final Runnable check;
        long readBytes;
        Source(FileChannel channel, long offset, long length, Runnable check) {
            this.channel = channel; this.offset = offset; this.length = length;
            this.check = check == null ? () -> {} : check;
        }
        byte[] bytes(long position, int count) throws IOException {
            check.run();
            if (position < 0 || count < 0 || count > MAX_TAG || position > length || count > length - position)
                throw new IOException("Truncated audio metadata");
            if (count > MAX_READ_BYTES - readBytes) throw new IOException("Audio metadata read limit");
            readBytes += count;
            ByteBuffer b = ByteBuffer.allocate(count);
            while (b.hasRemaining()) {
                check.run();
                int n = channel.read(b, offset + position + b.position());
                if (n <= 0) throw new IOException("Unreadable audio metadata");
            }
            return b.array();
        }
    }

    private static final class Picture {
        final int type;
        final byte[] bytes;
        Picture(int type, byte[] bytes) { this.type = type; this.bytes = bytes; }
    }
    private static Picture choose(Picture old, Picture newer) {
        return newer != null && (old == null || (old.type != 3 && newer.type == 3)) ? newer : old;
    }
    private static boolean front(Picture p) { return p != null && p.type == 3; }
    private static boolean image(byte[] b, int p, int n) {
        if (n < 4 || n > MAX_IMAGE || p < 0 || p > b.length || n > b.length - p) return false;
        return (u(b,p)==255 && u(b,p+1)==216 && u(b,p+2)==255)
            || (n >= 8 && u(b,p)==137 && at(b,p+1,"PNG\r\n\u001a\n"))
            || at(b,p,"GIF8") || at(b,p,"BM")
            || (n >= 12 && at(b,p,"RIFF") && at(b,p+8,"WEBP"))
            || at(b,p,"II*\0") || at(b,p,"MM\0*")
            || (n >= 12 && at(b,p+4,"ftyp"));
    }
    private static Picture picture(int type, byte[] b, int start, int end) {
        return image(b,start,end-start) ? new Picture(type,Arrays.copyOfRange(b,start,end)) : null;
    }

    private static Picture extract(Source s) throws IOException {
        if (s.length < 4) return null;
        byte[] header = s.bytes(0,(int)Math.min(12,s.length));
        long pos = 0;
        // Support stacked ID3v2 headers (e.g. re-tagged MP3s) and FLAC/AAC with leading ID3.
        for (int id3Depth = 0; id3Depth < 4 && at(header,0,"ID3"); id3Depth++) {
            Picture p = id3(s,pos,s.length);
            if (p != null) return p;
            if (header.length < 10) break;
            int tag = syncsafe(header,6);
            if (tag < 0 || tag > MAX_TAG) break;
            long nextPos = pos + 10L + tag + (u(header,3)==4 && (u(header,5)&16)!=0 ? 10 : 0);
            if (nextPos <= pos || nextPos > s.length - 4) {
                pos = nextPos;
                break;
            }
            pos = nextPos;
            header = s.bytes(pos,(int)Math.min(12,s.length-pos));
        }
        Picture found = null;
        if (pos <= s.length - 4) {
            if (at(header,0,"DSD ") && s.length-pos>=28 && le64(header,4)==28) {
                long offset = le64(s.bytes(pos+20,8),0);
                if (offset>=28 && offset<=s.length-pos-10) found=id3(s,pos+offset,s.length);
            } else if (at(header,0,"FRM8") || at(header,0,"caff")) {
                found = chunkedId3(s,pos,at(header,0,"FRM8"));
            } else if (be32(header,0)==0x1a45dfa3L) {
                found = matroska(s,pos,s.length,0,new int[1]);
            } else if (at(header,0,"fLaC")) found = flac(s,pos+4);
            else if (at(header,0,"OggS")) found = ogg(s,pos);
            else if (at(header,0,"RIFF") || at(header,0,"RIFX") || at(header,0,"RF64") || at(header,0,"FORM"))
                found = riff(s,pos,header);
            else if (header.length >= 8 && isMp4TopBox(header, 4))
                found = mp4(s,pos,s.length,0,false,new int[]{0});
            else if (header.length >= 12 && at(header,0,"\u0030\u0026\u00b2\u0075\u008e\u0066\u00cf\u0011"))
                found = asf(s,pos);
        }
        if (found != null) return found;
        Picture ape = apeAtEnd(s);
        if (ape != null || s.length < 20) return ape;
        // Appended ID3v2.4 may precede an ID3v1 trailer. Only trust matching
        // header/footer pairs within the existing source slice and read budget.
        long end = s.length;
        if (end >= 148 && at(s.bytes(end - 128, 3), 0, "TAG")) end -= 128;
        byte[] footer = s.bytes(end - 10, 10);
        if (!at(footer, 0, "3DI") || u(footer, 3) != 4 || (u(footer, 5) & 16) == 0) return null;
        int size = syncsafe(footer, 6);
        long start = end - 20 - size;
        if (size <= 0 || size > MAX_TAG || start < pos) return null;
        byte[] head = s.bytes(start, 10);
        if (!at(head, 0, "ID3")) return null;
        for (int i = 3; i < 10; i++) if (head[i] != footer[i]) return null;
        return id3(s, start, end - 10);
    }

    // CAF and DSDIFF store 64-bit big-endian chunk sizes, excluding the header.
    private static Picture chunkedId3(Source s,long pos,boolean dff) throws IOException {
        long end = s.length;
        if (dff) {
            if (end-pos<16 || !at(s.bytes(pos+12,4),0,"DSD ")) return null;
            long length=be64(s.bytes(pos+4,8),0);
            if (length<4 || length>end-pos-12) return null;
            end=pos+12+length;
        }
        pos+=dff?16:8;
        for (int i=0;i<MAX_STRUCTURES && end-pos>=12;i++) {
            byte[] h=s.bytes(pos,12);
            long length=be64(h,4);
            pos+=12;
            if (length<0 || length>end-pos) return null;
            if (at(h,0,"ID3 ") || at(h,0,"id3 ")) return id3(s,pos,pos+length);
            pos+=length;
            if (dff && (length&1)!=0 && pos<end) pos++;
        }
        return null;
    }

    // Only descend through Segment -> Attachments -> AttachedFile. Skip clusters,
    // fonts and unrelated images without reading their contents.
    private static Picture matroska(Source s,long pos,long end,int depth,int[] count) throws IOException {
        long data=-1;
        int length=0;
        boolean cover=false;
        while (pos<end && count[0]++<MAX_STRUCTURES) {
            byte[] h=s.bytes(pos,(int)Math.min(12,end-pos));
            int idBytes=Integer.numberOfLeadingZeros(u(h,0))-23;
            if (idBytes>4 || idBytes>=h.length) return null;
            long id=0;
            for (int i=0;i<idBytes;i++) id=(id<<8)|u(h,i);
            int n=Integer.numberOfLeadingZeros(u(h,idBytes))-23;
            if (n>8 || idBytes+n>h.length) return null;
            long size=u(h,idBytes)&(255>>n);
            for (int i=1;i<n;i++) size=(size<<8)|u(h,idBytes+i);
            pos+=idBytes+n;
            if (size==(1L<<(7*n))-1) {
                if (depth!=0 || id!=0x18538067L) return null;
                size=end-pos;
            }
            if (size>end-pos) return null;
            if ((depth==0 && id==0x18538067L) || (depth==1 && id==0x1941a469L)
                    || (depth==2 && id==0x61a7)) {
                Picture art=matroska(s,pos,pos+size,depth+1,count);
                if (art!=null) return art;
            } else if (depth==3 && id==0x466e && size>0 && size<=256) {
                String name=new String(s.bytes(pos,(int)size),StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
                int dot=name.lastIndexOf('.');
                String stem=dot>0?name.substring(0,dot):name;
                cover=stem.equals("cover") || stem.equals("small_cover") || stem.equals("front")
                    || stem.equals("cover_land") || stem.equals("small_cover_land");
            } else if (depth==3 && id==0x465c && size>0 && size<=MAX_IMAGE) {
                data=pos;
                length=(int)size;
            }
            pos+=size;
        }
        if (!cover || data<0 || pos!=end) return null;
        byte[] bytes=s.bytes(data,length);
        return image(bytes,0,length)?new Picture(3,bytes):null;
    }

    private static boolean isMp4TopBox(byte[] h, int off) {
        return at(h,off,"ftyp") || at(h,off,"styp") || at(h,off,"moov")
            || at(h,off,"free") || at(h,off,"skip") || at(h,off,"mdat")
            || at(h,off,"wide") || at(h,off,"pdin") || at(h,off,"uuid")
            || at(h,off,"meta");
    }

    // ID3v2.2 PIC and v2.3/v2.4 APIC, including unsynchronisation and non-syncsafe v2.4 sizes.
    private static Picture id3(Source s,long pos,long end) throws IOException {
        if (end-pos < 10) return null;
        byte[] h=s.bytes(pos,10);
        int version=u(h,3),flags=u(h,5),size=syncsafe(h,6);
        if (!at(h,0,"ID3") || version<2 || version>4 || size<=0 || size>MAX_TAG || size>end-pos-10
            || (version==2 && (flags&64)!=0)) return null;
        byte[] body=s.bytes(pos+10,size);
        int bodyEnd=body.length;
        if (version<4 && (flags&128)!=0) bodyEnd=stripUnsync(body,0,bodyEnd);
        int cursor=0;
        if (version>=3 && (flags&64)!=0) {
            if (bodyEnd<4) return null;
            long ext=version==3 ? be32(body,0)+4 : syncsafe(body,0);
            if (ext<(version==3?10:6) || ext>bodyEnd) return null;
            cursor=(int)ext;
        }
        Picture best=null;
        int headerSize=version==2?6:10;
        for (int frames=0; frames<MAX_STRUCTURES && cursor<=bodyEnd-headerSize; frames++) {
            s.check.run();
            if (body[cursor]==0) break;
            int p=cursor+headerSize;
            long len=version==2?be24(body,cursor+3):version==4?v24FrameLen(body,cursor,p,bodyEnd):be32(body,cursor+4);
            if (len<=0 || len>bodyEnd-p) break;
            int next=p+(int)len;
            boolean apic=version==2?at(body,cursor,"PIC"):at(body,cursor,"APIC");
            if (apic) {
                int format=version==2?0:u(body,cursor+9);
                boolean unsupported=version==3?(format&0xc0)!=0:version==4&&(format&0x0c)!=0;
                if (!unsupported) {
                    int start=p,limit=next;
                    // Compact only this frame; the original next offset still identifies
                    // the next v2.4 frame in the on-disk tag.
                    if (version==4 && ((format&2)!=0 || (flags&128)!=0)) {
                        limit=stripUnsync(body,p,next);
                    }
                    if ((version==3&&(format&0x20)!=0)||(version==4&&(format&0x40)!=0)) start++;
                    if (version==4&&(format&1)!=0) start+=4;
                    best=choose(best,apic(body,start,limit,version));
                    if (front(best)) return best;
                }
            }
            cursor=next;
        }
        return best;
    }

    /**
     * Resolves ID3v2.4 frame payload size safely when encoders write 32-bit big-endian
     * frame lengths instead of 28-bit syncsafe integers (e.g. APIC frames > 127 bytes).
     */
    private static long v24FrameLen(byte[] body, int cursor, int p, int bodyEnd) {
        int sync = syncsafe(body, cursor + 4);
        long raw = be32(body, cursor + 4);
        int max = bodyEnd - p;
        if (sync == raw) return (sync > 0 && sync <= max) ? sync : -1;
        boolean syncOk = sync > 0 && sync <= max && validV24Boundary(body, p + sync, bodyEnd);
        boolean rawOk = raw > 0 && raw <= max && validV24Boundary(body, p + (int) raw, bodyEnd);
        if (syncOk && !rawOk) return sync;
        if (rawOk && !syncOk) return raw;
        if (sync > 0 && sync <= max) return sync;
        if (raw > 0 && raw <= max) return raw;
        return -1;
    }

    private static boolean validV24Boundary(byte[] body, int offset, int bodyEnd) {
        if (offset == bodyEnd) return true;
        if (offset < 0 || offset > bodyEnd) return false;
        if (body[offset] == 0) return true;
        if (offset > bodyEnd - 10) return false;
        for (int i = 0; i < 4; i++) {
            int c = u(body, offset + i);
            if (!((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9'))) return false;
        }
        // Reserved bits in ID3v2.4 status/format flags must be clear on genuine headers.
        return (u(body, offset + 8) & 0x8F) == 0 && (u(body, offset + 9) & 0xB0) == 0;
    }

    private static int stripUnsync(byte[] b,int p,int end) {
        int out=p;
        while(p<end) {
            int v=u(b,p++);b[out++]=(byte)v;
            if(v==255 && p<end && b[p]==0) p++;
        }
        return out;
    }
    private static Picture apic(byte[] b,int p,int end,int version) {
        if (p<0 || end-p<5) return null;
        int enc=u(b,p++);
        if (enc>3) return null;
        if (version==2) {
            if (end-p<4 || at(b,p,"-->")) return null;
            p+=3;
        } else {
            int m=p;
            while(p<end && b[p]!=0) p++;
            if (p==end || (p-m==3 && at(b,m,"-->"))) return null;
            p++;
        }
        if(p>=end) return null;
        int type=u(b,p++);
        int step=(enc==1||enc==2)?2:1;
        int description = p;
        while (p <= end - step) {
            if (b[p] == 0 && (step == 1 || b[p+1] == 0)) {
                Picture standard = picture(type, b, p + step, end);
                if (standard != null) return standard;
                break;
            }
            p += step;
        }
        // Some writers omit the empty description terminator or write a
        // single NUL for UTF-16. Never scan arbitrary payloads for images.
        if (step == 2 && description < end && b[description] == 0)
            return picture(type, b, description + 1, end);
        return picture(type, b, description, end);
    }

    // Native FLAC PICTURE blocks (and the Vorbis picture-comment alternative).
    private static Picture flac(Source s,long pos) throws IOException {
        Picture best=null;
        for(int i=0;i<MAX_STRUCTURES && pos<=s.length-4;i++) {
            byte[] h=s.bytes(pos,4);
            int type=u(h,0)&127,len=be24(h,1);
            pos+=4;
            if(len>s.length-pos) return best;
            if(type==6 && len<=MAX_TAG) best=choose(best,flacPicture(s.bytes(pos,len)));
            if(type==4 && len<=MAX_TAG) best=choose(best,comments(s.bytes(pos,len),0));
            if(front(best)||(u(h,0)&128)!=0) return best;
            pos+=len;
        }
        return best;
    }
    private static Picture flacPicture(byte[] b) {
        if (b.length<32) return null;
        long type=be32(b,0),m=be32(b,4);
        if(m>b.length-8) return null;
        int p=8+(int)m;
        if(m==3 && at(b,8,"-->")) return null;
        if(p>b.length-4) return null;
        long description=be32(b,p);p+=4;
        if(description>b.length-p) return null;
        p+=(int)description;
        if(p>b.length-20) return null;
        p+=16; long n=be32(b,p);p+=4;
        if(n>b.length-p || n>MAX_IMAGE) return null;
        return picture((int)type,b,p,p+(int)n);
    }

    // WAV/RF64 and AIFF: skip the data/SSND body and read a local ID3 chunk.
    private static Picture riff(Source s,long pos,byte[] h) throws IOException {
        if(h.length<12) return null;
        boolean rf64=at(h,0,"RF64"),big=at(h,0,"RIFX")||at(h,0,"FORM");
        boolean wave=at(h,8,"WAVE"),aiff=at(h,8,"AIFF")||at(h,8,"AIFC");
        if(!wave&&!aiff) return null;
        long declared=big?be32(h,4):le32(h,4);
        long end=rf64?s.length:Math.min(s.length,pos+8+declared);
        long data64=-1;
        Picture best=null;
        pos+=12;
        for(int i=0;i<MAX_STRUCTURES && pos<=end-8;i++) {
            byte[] c=s.bytes(pos,8);
            long len=big?be32(c,4):le32(c,4);pos+=8;
            if(rf64&&at(c,0,"ds64")&&len>=28&&len<=end-pos) {
                byte[] ds=s.bytes(pos,28);
                data64=le64(ds,8);
            }
            if(rf64&&len==0xffffffffL&&at(c,0,"data")) len=data64;
            if(len<0||len>end-pos) return best;
            if(at(c,0,"id3 ")||at(c,0,"ID3 ")) {
                best=choose(best,id3(s,pos,pos+len));
                if(front(best)) return best;
            }
            pos+=len;
            if((len&1)!=0 && pos<end) pos++;
        }
        return best;
    }

    // ISO BMFF / QuickTime / iTunes: moov/udta/meta/ilst/covr/data. Do not traverse mdat.
    private static Picture mp4(Source s,long pos,long end,int depth,boolean cover,int[] count) throws IOException {
        if(depth>8) return null;
        for(;pos<=end-8 && count[0]++<MAX_STRUCTURES;) {
            byte[] h=s.bytes(pos,8);
            long len=be32(h,0),head=8;
            if(len==1) {
                if(end-pos<16) return null;
                len=be64(s.bytes(pos+8,8),0);head=16;
            } else if(len==0) len=end-pos;
            if(len<head||len>end-pos) return null;
            long body=pos+head,boxEnd=pos+len;
            if(cover && at(h,4,"data") && boxEnd-body>=8 && boxEnd-body-8<=MAX_IMAGE) {
                byte[] b=s.bytes(body+8,(int)(boxEnd-body-8));
                Picture p=picture(3,b,0,b.length);
                if(p!=null) return p;
            } else if(!cover&&(at(h,4,"moov")||at(h,4,"udta")||at(h,4,"ilst")||at(h,4,"meta")||at(h,4,"covr"))) {
                boolean isCovr = at(h,4,"covr");
                if(at(h,4,"meta") && boxEnd-body>=8) {
                    byte[] peek=s.bytes(body,8);
                    // QuickTime meta atoms start directly with a child atom (hdlr/ilst/keys/free),
                    // whereas ISO FullBox meta atoms carry a 4-byte version/flags prefix.
                    if(!(at(peek,4,"hdlr")||at(peek,4,"ilst")||at(peek,4,"keys")||at(peek,4,"free"))) {
                        body+=4;
                    }
                } else if(isCovr && boxEnd-body>=8 && boxEnd-body<=MAX_IMAGE) {
                    byte[] peek=s.bytes(body,(int)Math.min(12,boxEnd-body));
                    if(!at(peek,4,"data") && image(peek,0,peek.length)) {
                        byte[] rawImg=s.bytes(body,(int)(boxEnd-body));
                        Picture direct=picture(3,rawImg,0,rawImg.length);
                        if(direct!=null) return direct;
                    }
                }
                if(body<=boxEnd) {
                    Picture p=mp4(s,body,boxEnd,depth+1,isCovr,count);
                    if(p!=null) return p;
                }
            }
            pos=boxEnd;
        }
        return null;
    }

    // Positional APEv2 trailer check (supports optional 128-byte ID3v1 trailer after APETAGEX).
    private static Picture apeAtEnd(Source s) throws IOException {
        if (s.length < 32) return null;
        long footerEnd = s.length;
        byte[] tail = s.bytes(footerEnd - 32, 32);
        if (!at(tail, 0, "APETAGEX") && s.length >= 160) {
            byte[] id3v1Head = s.bytes(s.length - 128, 3);
            if (at(id3v1Head, 0, "TAG")) {
                footerEnd = s.length - 128;
                tail = s.bytes(footerEnd - 32, 32);
            }
        }
        if (!at(tail, 0, "APETAGEX")) return null;
        long tagSize = le32(tail, 12);
        long itemCount = le32(tail, 16);
        if (tagSize < 32 || tagSize > MAX_TAG || tagSize > footerEnd || itemCount <= 0) return null;
        int itemsLen = (int) (tagSize - 32);
        if (itemsLen <= 0) return null;
        byte[] items = s.bytes(footerEnd - tagSize, itemsLen);
        int p = 0;
        Picture best = null;
        for (int i = 0; i < itemCount && i < MAX_STRUCTURES && p <= items.length - 9; i++) {
            s.check.run();
            long valLen = le32(items, p);
            long flags = le32(items, p + 4);
            p += 8;
            int keyStart = p;
            while (p < items.length && items[p] != 0 && p - keyStart < 64) p++;
            if (p >= items.length || items[p] != 0) break;
            String key = new String(items, keyStart, p - keyStart, StandardCharsets.US_ASCII);
            p++;
            if (valLen < 0 || valLen > items.length - p) break;
            int valEnd = p + (int) valLen;
            int itemType = (int) ((flags >> 1) & 3);
            if (itemType == 1 && key.toLowerCase(Locale.ROOT).startsWith("cover art")) {
                int picType = key.toLowerCase(Locale.ROOT).contains("front") ? 3 : 0;
                int imgStart = p;
                if (!image(items, imgStart, valEnd - imgStart)) {
                    while (imgStart < valEnd && items[imgStart] != 0) imgStart++;
                    if (imgStart < valEnd) imgStart++;
                }
                if (imgStart < valEnd) {
                    best = choose(best, picture(picType, items, imgStart, valEnd));
                    if (front(best)) return best;
                }
            }
            p = valEnd;
        }
        return best;
    }

    // Ogg pages: follow a supported logical audio stream through its comment packet.
    private static Picture ogg(Source s,long pos) throws IOException {
        long limit=pos+Math.min(s.length-pos,MAX_TAG+1024L*1024L);
        long serial=-1;
        boolean audio=false, speex=false;
        ByteArrayOutputStream packet=new ByteArrayOutputStream();
        int packets=0;
        for(int page=0;page<MAX_STRUCTURES && pos<=limit-27;page++) {
            byte[] h=s.bytes(pos,27);
            if(!at(h,0,"OggS")||u(h,4)!=0) return null;
            int n=u(h,26);
            if(n>limit-pos-27) return null;
            byte[] lace=s.bytes(pos+27,n);
            long payload=pos+27+n,stream=le32(h,14);
            int bytes=0;for(byte v:lace) bytes+=v&255;
            if(bytes>limit-payload) return null;
            if(serial==-1) serial=stream;
            if(stream==serial) {
                if((u(h,5)&1)==0 && packet.size()!=0) return null;
                byte[] pageData=s.bytes(payload,bytes);
                int pageOffset=0;
                for(byte v:lace) {
                    int size=v&255;
                    if(packet.size()>MAX_TAG-size) return null;
                    if(size>0) packet.write(pageData,pageOffset,size);
                    pageOffset+=size;
                    if(size<255) {
                        byte[] b=packet.toByteArray();packet.reset();
                        if(packets++==0) {
                            speex=at(b,0,"Speex   ");
                            audio=speex||at(b,0,"OpusHead")||(b.length>=7&&u(b,0)==1&&at(b,1,"vorbis"));
                            if(!audio) return null;
                        } else {
                            if(speex) return comments(b,0);
                            if(at(b,0,"OpusTags")) return comments(b,8);
                            if(b.length>=7&&u(b,0)==3&&at(b,1,"vorbis")) return comments(b,7);
                            if(packets>=3) return null;
                        }
                    }
                }
            }
            pos+=27L+n+bytes;
        }
        return null;
    }
    private static Picture comments(byte[] b,int p) {
        if(p>b.length-4) return null;
        long vendor=le32(b,p);p+=4;
        if(vendor>b.length-p) return null;
        p+=(int)vendor;
        if(p>b.length-4) return null;
        long count=le32(b,p);p+=4;
        Picture best=null;
        for(int i=0;i<count && i<MAX_STRUCTURES;i++) {
            if(p>b.length-4) return best;
            long len=le32(b,p);p+=4;
            if(len>b.length-p) return best;
            int end=p+(int)len,eq=p;
            while(eq<end && b[eq]!='=' && eq-p<32) eq++;
            if(eq<end&&b[eq]=='=') {
                String name=new String(b,p,eq-p,StandardCharsets.US_ASCII);
                boolean nativePicture=name.equalsIgnoreCase("METADATA_BLOCK_PICTURE");
                if((nativePicture||name.equalsIgnoreCase("COVERART")) && end-eq-1<=MAX_TAG) {
                    try {
                        byte[] decoded=Base64.getDecoder().decode(Arrays.copyOfRange(b,eq+1,end));
                        best=choose(best,nativePicture?flacPicture(decoded):picture(0,decoded,0,decoded.length));
                        if(front(best)) return best;
                    } catch(IllegalArgumentException ignored) {}
                }
            }
            p=end;
        }
        return best;
    }

    // WMA/ASF: both legacy small descriptors and the Metadata Library
    // (32-bit value lengths, commonly used for full-size embedded pictures).
    private static Picture asf(Source s,long pos) throws IOException {
        if(s.length-pos<30) return null;
        byte[] h=s.bytes(pos,30);
        if(!guid(h,"3026b2758e66cf11a6d900aa0062ce6c")) return null;
        long len=le64(h,16);
        if(len<30||len>s.length-pos) return null;
        return asfObjects(s,pos+30,pos+len,0,new int[]{0});
    }
    private static Picture asfObjects(Source s,long pos,long end,int depth,int[] objects) throws IOException {
        if(depth>2) return null;
        Picture best=null;
        for(;pos<=end-24 && objects[0]++<MAX_STRUCTURES;) {
            byte[] obj=s.bytes(pos,24);
            long size=le64(obj,16);
            if(size<24||size>end-pos) break;
            long body=pos+24,bodySize=size-24;
            boolean extended=guid(obj,"40a4d0d207e3d21197f000a0c95ea850");
            boolean library=guid(obj,"941c23449894d149a1411d134e457054")
                ||guid(obj,"eacbf8c5af5b77488467aa8c44fa4cca");
            if((extended||library)&&bodySize<=MAX_TAG) {
                best=choose(best,asfDescriptors(s.bytes(body,(int)bodySize),library));
            } else if(guid(obj,"b503bf5f2ea9cf118ee300c00c205365")&&bodySize>=22) {
                byte[] prefix=s.bytes(body,22);
                long declared=le32(prefix,18);
                if(declared<=bodySize-22)
                    best=choose(best,asfObjects(s,body+22,body+22+declared,depth+1,objects));
            }
            if(front(best)) return best;
            pos+=size;
        }
        return best;
    }
    private static Picture asfDescriptors(byte[] b,boolean library) {
        if(b.length<2) return null;
        Picture best=null;
        int count=le16(b,0),p=2;
        for(int j=0;j<count && j<MAX_STRUCTURES;j++) {
            int nameLen,kind;long n;
            if(library) {
                // Language/reserved + stream, name length, type, 32-bit data length.
                if(p>b.length-12) break;
                nameLen=le16(b,p+4);kind=le16(b,p+6);n=le32(b,p+8);p+=12;
                if(nameLen>b.length-p) break;
            } else {
                if(p>b.length-2) break;
                nameLen=le16(b,p);p+=2;
                if(nameLen>b.length-p||b.length-p-nameLen<4) break;
                kind=le16(b,p+nameLen);n=le16(b,p+nameLen+2);
            }
            String name=new String(b,p,nameLen,StandardCharsets.UTF_16LE).replace("\0","");
            p+=nameLen+(library?0:4);
            if(n>b.length-p) break;
            if(kind==1&&name.equalsIgnoreCase("WM/Picture")) {
                best=choose(best,asfPicture(b,p,p+(int)n));
                if(front(best)) return best;
            }
            p+=(int)n;
        }
        return best;
    }
    private static boolean guid(byte[] b,String hex) {
        if(b.length<16||hex.length()!=32) return false;
        for(int i=0;i<16;i++) {
            int value=(Character.digit(hex.charAt(2*i),16)<<4)|Character.digit(hex.charAt(2*i+1),16);
            if(u(b,i)!=value) return false;
        }
        return true;
    }
    private static Picture asfPicture(byte[] b,int p,int end) {
        if(end-p<5) return null;
        int type=u(b,p++);
        long n=le32(b,p);p+=4;
        // MIME type and description are two UTF-16LE null-terminated strings.
        for(int i=0;i<2;i++) {
            while(p<=end-2 && (b[p]!=0||b[p+1]!=0)) p+=2;
            if(p>end-2) return null;
            p+=2;
        }
        if(n>end-p||n>MAX_IMAGE) return null;
        return picture(type,b,p,p+(int)n);
    }

    private static int u(byte[] b,int p) { return b[p]&255; }
    private static boolean at(byte[] b,int p,String value) {
        if(p<0||p>b.length||value.length()>b.length-p) return false;
        for(int i=0;i<value.length();i++) if(u(b,p+i)!=value.charAt(i)) return false;
        return true;
    }
    private static int be24(byte[] b,int p) {return (u(b,p)<<16)|(u(b,p+1)<<8)|u(b,p+2);}
    private static long be32(byte[] b,int p) {return ((long)u(b,p)<<24)|be24(b,p+1);}
    private static int le16(byte[] b,int p) {return u(b,p)|(u(b,p+1)<<8);}
    private static long le32(byte[] b,int p) {return (long)le16(b,p)|((long)le16(b,p+2)<<16);}
    private static long be64(byte[] b,int p) {
        long high=be32(b,p),low=be32(b,p+4);
        return high>0x7fffffffL?-1:(high<<32)|low;
    }
    private static long le64(byte[] b,int p) {
        long high=le32(b,p+4),low=le32(b,p);
        return high>0x7fffffffL?-1:(high<<32)|low;
    }
    private static int syncsafe(byte[] b,int p) {
        int v=0;
        for(int i=0;i<4;i++) {int n=u(b,p+i);if(n>127)return -1;v=(v<<7)|n;}
        return v;
    }
}
