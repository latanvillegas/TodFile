package com.example.core.fs;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.CancellationException;

/** Standalone JDK-compatible checks, also invoked by LocalAudioArtworkReaderTest. */
public final class LocalAudioArtworkReaderRegression {
    private LocalAudioArtworkReaderRegression() {}
    private static final byte[] PNG = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAIAAAAlC+aJAAAACXBIWXMAAAABAAAAAQBPJcTWAAAAcElEQVR4nO3PAQkAAAyEwO/febAYIggXQHebGl/QgBxf0IAcX9CAHF/QgBxf0IAcX9CAHF/QgBxf0IAcX9CAHF/QgBxf0IAcX9CAHF/QgBxf0IAcX9CAHF/QgBxf0IAcX9CAHF/QgBxf0IAcX9CA3ANcoNDiu2vTdwAAAABJRU5ErkJggg==");
    private static final byte[] JPEG = {(byte)255,(byte)216,(byte)255,(byte)224,1,2,3,(byte)255,(byte)217};
    private static final Runnable ACTIVE = () -> {};

    private static byte[] ascii(String s) {return s.getBytes(StandardCharsets.ISO_8859_1);}
    private static byte[] be(int n) {return ByteBuffer.allocate(4).putInt(n).array();}
    private static byte[] le(int n) {return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(n).array();}
    private static byte[] le16(int n) {return ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort((short)n).array();}
    private static byte[] le64(long n) {return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(n).array();}
    private static byte[] be24(int n) {return new byte[]{(byte)(n>>>16),(byte)(n>>>8),(byte)n};}
    private static byte[] sync(int n) {return new byte[]{(byte)(n>>>21&127),(byte)(n>>>14&127),(byte)(n>>>7&127),(byte)(n&127)};}
    private static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for(byte[] part:parts) out.write(part,0,part.length);
        return out.toByteArray();
    }
    private static File file(Path dir,String name,byte[] bytes) throws IOException {
        Path target=dir.resolve(name);Files.write(target,bytes);return target.toFile();
    }
    private static void same(byte[] expected,byte[] actual,String label) {
        if(!Arrays.equals(expected,actual)) throw new AssertionError(label);
    }
    private static void check(boolean condition,String label) {
        if(!condition) throw new AssertionError(label);
    }
    private static void readEquals(Path dir,String name,byte[] container,byte[] expected) throws IOException {
        File f=file(dir,name,container);
        same(expected,LocalAudioArtworkReader.read(f,ACTIVE),name+" artwork");
        same(container,Files.readAllBytes(f.toPath()),name+" must remain byte-identical");
    }

    private static byte[] apic(byte[] image,int type) {
        return cat(new byte[]{0},ascii("image/png"),new byte[]{0,(byte)type,0},image);
    }
    private static byte[] frame23(byte[] image,int type) {
        byte[] body=apic(image,type);
        return cat(ascii("APIC"),be(body.length),new byte[2],body);
    }
    private static byte[] id3(int version,int flags,byte[] body) {
        return cat(ascii("ID3"),new byte[]{(byte)version,0,(byte)flags},sync(body.length),body);
    }
    private static byte[] tag(byte[] picture) {return id3(3,0,frame23(picture,3));}
    private static byte[] flacPicture(byte[] art,int type) {
        byte[] mime=ascii("image/png");
        return cat(be(type),be(mime.length),mime,be(0),be(64),be(64),be(24),be(0),be(art.length),art);
    }
    private static byte[] chunk(String name,byte[] body,boolean big) {
        return cat(ascii(name),big?be(body.length):le(body.length),body,new byte[body.length&1]);
    }
    private static byte[] atom(String name,byte[] body) {return cat(be(body.length+8),ascii(name),body);}
    private static byte[] unsync(byte[] bytes) {
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        for(int i=0;i<bytes.length;i++) {
            int v=bytes[i]&255;
            b.write(v);
            if(v==255&&(i+1==bytes.length||bytes[i+1]==0||(bytes[i+1]&255)>=224)) b.write(0);
        }
        return b.toByteArray();
    }

    public static void id3Variants(Path dir) throws IOException {
        byte[] shortDesc = cat(new byte[]{1}, ascii("image/png"), new byte[]{0,3,0}, PNG);
        readEquals(dir,"short-desc.mp3",id3(3,0,cat(ascii("APIC"),be(shortDesc.length),new byte[2],shortDesc)),PNG);
        byte[] noDesc = cat(new byte[]{0},ascii("image/png"),new byte[]{0,3},PNG);
        readEquals(dir,"missing-desc.mp3",id3(3,0,cat(ascii("APIC"),be(noDesc.length),new byte[2],noDesc)),PNG);
        byte[] payload = apic(PNG,3);
        byte[] appended = id3(4,16,cat(ascii("APIC"),sync(payload.length),new byte[2],payload));
        byte[] footer = cat(ascii("3DI"),Arrays.copyOfRange(appended,3,10));
        readEquals(dir,"footer.mp3",cat(new byte[512],appended,footer,ascii("TAG"),new byte[125]),PNG);
        footer[4] = 1;
        readEquals(dir,"wrong-footer.mp3",cat(new byte[512],appended,footer),null);
        readEquals(dir,"front-priority.mp3",id3(3,0,cat(frame23(JPEG,4),frame23(PNG,3))),PNG);
        byte[] pic=cat(new byte[]{0},ascii("PNG"),new byte[]{3,0},PNG);
        readEquals(dir,"v22.mp3",id3(2,0,cat(ascii("PIC"),be24(pic.length),pic)),PNG);
        byte[] frame=frame23(JPEG,3);
        readEquals(dir,"v23-unsync.mp3",id3(3,128,unsync(frame)),JPEG);
        byte[] data=unsync(apic(JPEG,3));
        readEquals(dir,"v24-unsync.aac",id3(4,0,cat(ascii("APIC"),sync(data.length),new byte[]{0,2},data)),JPEG);

        // Non-syncsafe 32-bit big-endian APIC size > 127 bytes inside ID3v2.4
        byte[] largePng=cat(PNG,new byte[300]);
        byte[] nonSyncApic=apic(largePng,3);
        readEquals(dir,"v24-nonsyncsafe.mp3",id3(4,0,cat(ascii("APIC"),be(nonSyncApic.length),new byte[2],nonSyncApic)),largePng);

        // Stacked ID3v2 headers (text-only outer tag followed by inner APIC tag)
        byte[] tit2Body=cat(new byte[]{3},ascii("Stacked Title"));
        byte[] textOnlyId3=id3(3,0,cat(ascii("TIT2"),be(tit2Body.length),new byte[2],tit2Body));
        readEquals(dir,"stacked-id3.mp3",cat(textOnlyId3,tag(PNG),new byte[64]),PNG);

        // APEv2 Cover Art (Front) trailer with optional 128-byte ID3v1 TAG tail
        byte[] apeVal=cat(ascii("cover.png"),new byte[]{0},PNG);
        byte[] apeItem=cat(le(apeVal.length),le(2),ascii("Cover Art (Front)"),new byte[]{0},apeVal);
        byte[] apeFooter=cat(ascii("APETAGEX"),le(2000),le(apeItem.length+32),le(1),le(0),new byte[8]);
        byte[] id3v1=cat(ascii("TAG"),new byte[125]);
        readEquals(dir,"apev2-tail.mp3",cat(new byte[256],apeItem,apeFooter,id3v1),PNG);
    }

    private static byte[] ebml(byte[] id, byte[] data) {
        return cat(id, new byte[]{(byte)(0x40 | (data.length>>8)),(byte)data.length},data);
    }
    private static byte[] mka(String name) {
        byte[] attachment=cat(ebml(new byte[]{0x46,0x6e},ascii(name)),ebml(new byte[]{0x46,0x5c},PNG));
        return cat(ebml(be(0x1a45dfa3),new byte[0]),ebml(be(0x18538067),
            ebml(be(0x1941a469),ebml(new byte[]{0x61,(byte)0xa7},attachment))));
    }
    public static void waveAndFlac(Path dir) throws IOException {
        byte[] cover=tag(PNG);
        byte[] size=ByteBuffer.allocate(8).putLong(cover.length).array();
        readEquals(dir,"cover.dsf",cat(ascii("DSD "),le64(28),le64(60+cover.length),
            le64(60),new byte[32],cover),PNG);
        readEquals(dir,"invalid.dsf",cat(ascii("DSD "),le64(28),le64(28),le64(Long.MAX_VALUE)),null);
        readEquals(dir,"cover.caf",cat(ascii("caff"),new byte[4],ascii("id3 "),size,cover),PNG);
        readEquals(dir,"cover.dff",cat(ascii("FRM8"),ByteBuffer.allocate(8).putLong(16+cover.length).array(),
            ascii("DSD ID3 "),size,cover),PNG);
        readEquals(dir,"cover.mka",mka("Cover.PNG"),PNG);
        readEquals(dir,"unrelated.mka",mka("screenshot.png"),null);
        readEquals(dir,"truncated.mka",Arrays.copyOf(mka("cover.png"),21),null);
        readEquals(dir,"invalid-size.mka",cat(be(0x1a45dfa3),new byte[10]),null);
        byte[] speex=comment(new byte[0],ascii("COVERART="+Base64.getEncoder().encodeToString(JPEG)));
        readEquals(dir,"cover.spx",cat(oggPage(0,2,new byte[]{8},ascii("Speex   ")),
            oggPage(1,0,new byte[]{(byte)speex.length},speex)),JPEG);
        byte[] wave=cat(ascii("WAVE"),chunk("data",new byte[1024*1024],false),chunk("id3 ",tag(PNG),false));
        readEquals(dir,"tail-id3.wav",cat(ascii("RIFF"),le(wave.length),wave),PNG);
        byte[] aiff=cat(ascii("AIFF"),chunk("SSND",new byte[16],true),chunk("ID3 ",tag(PNG),true));
        readEquals(dir,"cover.aiff",cat(ascii("FORM"),be(aiff.length),aiff),PNG);
        byte[] back=flacPicture(JPEG,4),front=flacPicture(PNG,3);
        readEquals(dir,"cover.flac",cat(ascii("fLaC"),new byte[]{6},be24(back.length),back,
            new byte[]{(byte)134},be24(front.length),front),PNG);
    }

    private static byte[] oggPage(int seq,int flags,byte[] lace,byte[] payload) {
        return cat(ascii("OggS"),new byte[]{0,(byte)flags},new byte[8],le(17),le(seq),new byte[4],
            new byte[]{(byte)lace.length},lace,payload);
    }
    private static byte[] comment(byte[] prefix,byte[] value) {
        return cat(prefix,le(0),le(1),le(value.length),value);
    }
    public static void mp4AndOgg(Path dir) throws IOException {
        byte[] mp4=cat(atom("ftyp",ascii("M4A ")),atom("mdat",new byte[1024]),
            atom("moov",atom("udta",atom("meta",cat(new byte[4],
                atom("ilst",atom("covr",atom("data",cat(new byte[8],PNG)))))))));
        readEquals(dir,"cover.m4a",mp4,PNG);
        // QuickTime-style meta box without 4-byte FullBox version/flags prefix
        byte[] qtMp4=cat(atom("ftyp",ascii("M4A ")),
            atom("moov",atom("meta",cat(atom("hdlr",new byte[16]),
                atom("ilst",atom("covr",atom("data",cat(new byte[8],PNG))))))));
        readEquals(dir,"qt-meta.m4a",qtMp4,PNG);
        byte[] value=ascii("METADATA_BLOCK_PICTURE="+Base64.getEncoder().encodeToString(flacPicture(PNG,3)));
        byte[] tags=comment(ascii("OpusTags"),value);
        byte[] head=ascii("OpusHead");
        byte[] ogg=cat(oggPage(0,2,new byte[]{(byte)head.length},head),
            oggPage(1,0,new byte[]{(byte)255},Arrays.copyOfRange(tags,0,255)),
            oggPage(2,1,new byte[]{(byte)(tags.length-255)},Arrays.copyOfRange(tags,255,tags.length)));
        readEquals(dir,"cover.opus",ogg,PNG);
        byte[] vorbis=cat(new byte[]{1},ascii("vorbis"));
        byte[] vc=comment(cat(new byte[]{3},ascii("vorbis")),ascii("COVERART="+Base64.getEncoder().encodeToString(PNG)));
        byte[] vorbisPages=cat(oggPage(0,2,new byte[]{(byte)vorbis.length},vorbis),
            oggPage(1,0,new byte[]{(byte)255},Arrays.copyOfRange(vc,0,255)),
            oggPage(2,1,new byte[]{(byte)(vc.length-255)},Arrays.copyOfRange(vc,255,vc.length)));
        readEquals(dir,"cover.ogg",vorbisPages,PNG);
    }

    public static void wma(Path dir) throws IOException {
        byte[] name="WM/Picture".getBytes(StandardCharsets.UTF_16LE);
        byte[] art=cat(new byte[]{3},le(PNG.length),"image/png".getBytes(StandardCharsets.UTF_16LE),
            new byte[4],PNG);
        byte[] data=cat(le16(1),le16(name.length),name,le16(1),le16(art.length),art);
        byte[] ext=cat(ascii("\u0040\u00a4\u00d0\u00d2\u0007\u00e3\u00d2\u0011\u0097\u00f0\u0000\u00a0\u00c9\u005e\u00a8\u0050"),
            le64(24+data.length),data);
        byte[] header=cat(ascii("\u0030\u0026\u00b2\u0075\u008e\u0066\u00cf\u0011\u00a6\u00d9\u0000\u00aa\u0000\u0062\u00ce\u006c"),
            le64(30+ext.length),le(1),new byte[]{1,2},ext);
        readEquals(dir,"cover.wma",header,PNG);

        // Header Extension containing a Metadata Library descriptor with DWORD size.
        byte[] record=cat(le16(1),new byte[4],le16(name.length),le16(1),le(art.length),name,art);
        byte[] library=cat(hex("941c23449894d149a1411d134e457054"),le64(24+record.length),record);
        byte[] extensionData=cat(new byte[18],le(library.length),library);
        byte[] extension=cat(hex("b503bf5f2ea9cf118ee300c00c205365"),le64(24+extensionData.length),extensionData);
        byte[] libraryHeader=cat(hex("3026b2758e66cf11a6d900aa0062ce6c"),le64(30+extension.length),
            le(1),new byte[]{1,2},extension);
        readEquals(dir,"library-cover.wma",libraryHeader,PNG);
    }
    private static byte[] hex(String value) {
        byte[] b=new byte[value.length()/2];
        for(int i=0;i<b.length;i++) b[i]=(byte)Integer.parseInt(value.substring(i*2,i*2+2),16);
        return b;
    }

    public static void boundariesAndVariants(Path dir) throws IOException {
        readEquals(dir,"no-art.wav",cat(ascii("RIFF"),le(4),ascii("WAVE")),null);
        readEquals(dir,"truncated.mp3",cat(ascii("ID3"),new byte[]{3,0,0},sync(2000),new byte[10]),null);
        readEquals(dir,"unknown.bin",new byte[100],null);
        byte[] embedded=tag(PNG);
        File offset=file(dir,"offset.bin",cat(new byte[51],embedded,new byte[7]));
        try(FileInputStream in=new FileInputStream(offset)) {
            same(PNG,LocalAudioArtworkReader.read(in.getChannel(),51,embedded.length,ACTIVE),"bounded descriptor");
            same(null,LocalAudioArtworkReader.read(in.getChannel(),51,embedded.length-1,ACTIVE),"truncated descriptor");
        }
        File wav=file(dir,"same-song.wav",ascii("RIFF"));
        file(dir,"same-song.mp3",tag(PNG));
        file(dir,"other-song.flac",tag(JPEG));
        same(PNG,LocalAudioArtworkReader.readMatchingVariant(wav,ACTIVE),"same name alternate version");
        file(dir,"same-song.flac",tag(JPEG));
        same(null,LocalAudioArtworkReader.readMatchingVariant(wav,ACTIVE),"conflicting alternate pictures");

        // Explicit take/export suffix fallback must match base song without colliding numbered tracks
        file(dir,"Alabanza en Gozo.mp3",tag(PNG));
        File take=file(dir,"Alabanza en Gozo (Instrumental).mp3",new byte[]{0,1,2});
        same(PNG,LocalAudioArtworkReader.readMatchingVariant(take,ACTIVE),"instrumental take inherits base cover");
        File numbered=file(dir,"Alabanza en Gozo 2.mp3",new byte[]{0,1,2});
        same(null,LocalAudioArtworkReader.readMatchingVariant(numbered,ACTIVE),"plain numbered sequel must not inherit");

        try {
            LocalAudioArtworkReader.read(offset,()->{throw new CancellationException("cancel");});
            throw new AssertionError("Cancellation was swallowed");
        } catch(CancellationException expected) {
            check(true,"cancellation");
        }
    }

    public static void main(String[] args) throws Exception {
        Path dir=Files.createTempDirectory("tod-artwork-regression");
        try {
            id3Variants(dir);System.out.println("PASS ID3v2.2, v2.3/v2.4, non-syncsafe, stacked ID3, APEv2, front selection and unsync");
            waveAndFlac(dir);System.out.println("PASS DSF, DFF, CAF, MKA, Speex, WAV tail ID3, AIFF, FLAC and invalid metadata");
            mp4AndOgg(dir);System.out.println("PASS M4A (ISO + QuickTime meta), Vorbis and Opus across Ogg pages");
            wma(dir);System.out.println("PASS WMA binary WM/Picture");
            boundariesAndVariants(dir);System.out.println("PASS no artwork, truncated metadata, descriptor bounds, alternate versions, cancellation");
        } finally {
            try(var files=Files.list(dir)) {
                for(Path f:files.toList()) Files.deleteIfExists(f);
            }
            Files.deleteIfExists(dir);
        }
    }
}
