#extension GL_OES_EGL_image_external : require
// EFFECT_IDS
precision highp float;
varying vec2 uv;
uniform samplerExternalOES cam;
uniform mat4 st;
uniform int mode;
uniform vec2 sourceSize;
uniform float transportKind,mediaReduce,cableKind,upconvert,transportDamage,transportLoss,transportNoise,networkStall,refreshBand,networkSeed,refreshSeed;
// Compiled mechanism parameters. Only the current fault's named values are bound.
uniform float identitySeed,eventSeed,grainSeed;
uniform float pixelDensity,columnDensity,hotFraction,hotValue,sensorNoise;
uniform float exposureDepth,exposurePhase,scanPhase,integration;
uniform float weakRows,rowGroups,rowOffset,readoutShear,lineLoss,linePosition,lineHeight,lineRetention;
uniform float bitProbability,bitIndex,bitBlock;
uniform float byteOffset,addressRegion,addressProbability;
uniform float cfaCoverage,cfaPhase,cfaRegion,interpolationMix,sampleScale;
uniform float chromaOffset,chromaAngle,chromaBlock;
uniform float paletteMix,palettePhase,paletteCycles;
uniform float quantLevels,blockColumns,blockError,blockOffset;
uniform float streamKind;
uniform float fpvColorScale,fpvColorX,fpvColorY;
uniform float fpvNoise,fpvBurst,fpvBandCenter,fpvBandWidth,fpvChroma,fpvShift,fpvSoftness;
uniform float streamLoss,streamColumns,concealment;
uniform float tapeDamage;
#ifdef STREAM_MEMORY
uniform sampler2D prior;
uniform float datamosh,feedback,lineDecay,historyStep,historyClock;
#endif
uniform float tapeBandwidth,trackingOffset,trackingWave,trackingPhase,trackingSlip,tapeDropout,dropoutPosition,tapeNoise;
uniform float scanDepth,scanLines,phosphorMix,convergenceOffset,syncOffset;
uniform float blurX,blurY,noiseAmplitude,noiseGrain,smearAmount,smearLength,smearThreshold;
float hash(vec2 p){return fract(sin(dot(p,vec2(127.1,311.7)))*43758.5453);}
// Pixel sites need a bounded hash: mobile sin() loses entropy for large coordinate arguments,
// turning sparse damage into broad solid regions. RAW has its own integer-domain hash.
float damageHash(vec2 p){
    vec3 q=fract(vec3(p.x,p.y,p.x)*.1031);
    q+=dot(q,q.yzx+33.33);
    return fract((q.x+q.y)*q.z);
}
float fpvCloud(vec2 p){
    // Analytic smooth field avoids lattice seams from mobile GPU hash precision.
    return (sin(p.x*1.7+sin(p.y*1.3))+sin(p.y*1.9+cos(p.x*.9)))*.25;
}
vec3 sampleAt(vec2 p){p=clamp(p,vec2(.00001),vec2(.99999));return texture2D(cam,(st*vec4(p,0.,1.)).xy).rgb;}
// Synthetic RGGB mosaic reconstructed from processed RGB, not access to sensor RAW.
float mosaic(vec2 pixel,vec2 cell){
    vec3 rgb=sampleAt((pixel+.5)*cell);vec2 phase=mod(pixel,2.);
    return phase.y<.5?(phase.x<.5?rgb.r:rgb.g):(phase.x<.5?rgb.g:rgb.b);
}
vec3 interpolateCfa(vec2 pixel,vec2 cell,vec2 offset){
    vec2 phase=mod(pixel+offset,2.);
    float v=mosaic(pixel,cell);
    float horizontal=(mosaic(pixel+vec2(-1.,0.),cell)+mosaic(pixel+vec2(1.,0.),cell))*.5;
    float vertical=(mosaic(pixel+vec2(0.,-1.),cell)+mosaic(pixel+vec2(0.,1.),cell))*.5;
    float diagonal=(mosaic(pixel+vec2(-1.,-1.),cell)+mosaic(pixel+vec2(1.,-1.),cell)+mosaic(pixel+vec2(-1.,1.),cell)+mosaic(pixel+vec2(1.,1.),cell))*.25;
    if(phase.y<.5)return phase.x<.5?vec3(v,(horizontal+vertical)*.5,diagonal):vec3(horizontal,v,vertical);
    return phase.x<.5?vec3(vertical,v,horizontal):vec3(diagonal,(horizontal+vertical)*.5,v);
}
vec3 brokenDemosaic(vec2 pixel,vec2 cell,float seed){
    // Keep the CFA phase correct, but replace edge-aware interpolation with inconsistent,
    // one-sided neighbors. This is an ISP interpolation error, not a CFA phase change.
    vec2 phase=mod(pixel,2.);
    vec2 direction=vec2(hash(floor(pixel/8.)+seed)<.5?-1.:1.,hash(floor(pixel/8.)+seed+37.)<.5?-1.:1.);
    float v=mosaic(pixel,cell),horizontal=mosaic(pixel+vec2(direction.x,0.),cell);
    float vertical=mosaic(pixel+vec2(0.,direction.y),cell),diagonal=mosaic(pixel+direction,cell);
    if(phase.y<.5)return phase.x<.5?vec3(v,horizontal,diagonal):vec3(horizontal,v,vertical);
    return phase.x<.5?vec3(vertical,v,horizontal):vec3(diagonal,vertical,v);
}

vec3 toYuv(vec3 c){return vec3(dot(c,vec3(.299,.587,.114)),dot(c,vec3(-.14713,-.28886,.436)),dot(c,vec3(.615,-.51499,-.10001)));}
vec3 fromYuv(vec3 c){return vec3(c.x+1.13983*c.z,c.x-.39465*c.y-.5806*c.z,c.x+2.03211*c.y);}
vec3 pixelDamage(vec3 c,vec2 p){
    vec2 px=floor(p*sourceSize);float col=damageHash(vec2(px.x,identitySeed)),site=damageHash(px+identitySeed);
    if(col<columnDensity)c=damageHash(vec2(px.x,identitySeed+71.))<hotFraction?vec3(hotValue):vec3(0.);
    else if(site<pixelDensity)c=damageHash(px+identitySeed+71.)<hotFraction?vec3(hotValue):vec3(0.);
    c+=(damageHash(px+grainSeed)-.5)*sensorNoise;
    return c;
}
void main(){
    vec2 p=uv;vec3 clean=sampleAt(p),c=clean;
    if(mode==FX_MOTION_BLUR){
        if(abs(blurX)+abs(blurY)>0.){
            c=vec3(0.);
            for(int i=0;i<9;i++)c+=sampleAt(p+vec2(blurX,blurY)*(float(i)/8.-.5));
            c/=9.;
        }
    }else if(mode==FX_THERMAL_NOISE){
        vec2 px=floor(p*sourceSize/max(1.,noiseGrain));
        float noise=damageHash(px+grainSeed)+damageHash(px+grainSeed+19.)+damageHash(px+grainSeed+73.)-1.5;
        c+=noise*noiseAmplitude;
    }else if(mode==FX_SMEAR){
        if(smearAmount>0.&&smearLength>0.){
            vec3 trail=vec3(0.);
            for(int i=0;i<8;i++){
                vec3 source=sampleAt(p+vec2(0.,(float(i)/7.-.5)*smearLength));
                float brightness=dot(source,vec3(.299,.587,.114));
                trail+=source*max(0.,brightness-smearThreshold)/max(.01,1.-smearThreshold);
            }
            c+=trail*(smearAmount/8.);
        }
    }else if(mode==FX_PIXEL_DAMAGE){
        c=pixelDamage(c,p);
    }else if(mode==FX_EXPOSURE){
        c=clean*(1.-exposureDepth*(.5+.5*integration*sin(p.y*scanPhase+exposurePhase)));
    }else if(mode==FX_ROW_ERROR){
        float row=floor(p.y*rowGroups);
        if(hash(vec2(row,identitySeed))<weakRows)p.x+=(hash(vec2(row,identitySeed+17.))-.5)*rowOffset;
        p.x+=(p.y-.5)*readoutShear;
        // Pair-aligned replay models row readout, not CFA phase mistakes.
        float start=floor(linePosition*sourceSize.y/2.)*2.;
        if(p.y>=start/sourceSize.y&&p.y<start/sourceSize.y+lineHeight&&lineLoss>0.){
            float previous=start-2.+mod(floor(p.y*sourceSize.y),2.);
            vec3 retained=previous<0.?vec3(0.):sampleAt(vec2(p.x,(previous+.5)/sourceSize.y))*lineRetention;
            c=mix(sampleAt(p),retained,lineLoss);
        }else c=sampleAt(p);
        if(p.x<0.||p.x>1.)c=vec3(0.);
    }else if(mode==FX_BIT_ERROR){
        vec2 block=floor(p*sourceSize/vec2(bitBlock,max(1.,bitBlock*.5)));
        if(hash(block+eventSeed)<bitProbability){vec3 bytes=floor(clean*255.);float bit=exp2(floor(bitIndex*7.+.5));vec3 present=mod(floor(bytes/bit),2.);c=(bytes+bit*(1.-2.*present))/255.;}
    }else if(mode==FX_ADDRESS_ERROR){
        // Representation is RGB8 interleaved bytes. No encoded bitstream is claimed here.
        vec2 size=max(vec2(1.),floor(sourceSize)),pixel=min(floor(p*size),size-1.);float index=pixel.x*3.;
        if(byteOffset>0.&&hash(vec2(floor(index/addressRegion),pixel.y+identitySeed))<addressProbability){
            vec3 shifted=vec3(0.);
            for(int channel=0;channel<3;channel++){
                float address=index+float(channel)+byteOffset,linear=floor(address/3.);
                vec2 q=vec2(mod(linear,size.x),pixel.y+floor(linear/size.x));vec3 value=q.y<size.y?sampleAt((q+.5)/size):vec3(0.);
                float component=mod(address,3.),v=component<.5?value.r:component<1.5?value.g:value.b;
                if(channel==0)shifted.r=v;else if(channel==1)shifted.g=v;else shifted.b=v;
            }c=shifted;
        }
    }else if(mode==FX_CFA_ERROR){
        vec2 pixel=floor(p*sourceSize);
        if(hash(floor(pixel/cfaRegion)+identitySeed)<cfaCoverage){vec2 offset=cfaPhase<.5?vec2(1.,0.):cfaPhase<1.5?vec2(0.,1.):vec2(1.,1.);c=interpolateCfa(pixel,1./sourceSize,offset);}
    }else if(mode==FX_DEMOSAIC_ERROR){
        vec2 cell=vec2(sampleScale)/sourceSize,pixel=floor(p/cell);c=mix(clean,brokenDemosaic(pixel,cell,identitySeed),interpolationMix);
    }else if(mode==FX_CHROMA_ERROR){
        vec2 d=vec2(cos(chromaAngle),sin(chromaAngle))*chromaOffset;
        vec2 grid=max(vec2(1.),sourceSize/vec2(chromaBlock,max(1.,chromaBlock*.5)));
        vec2 samplePos=(floor((p+d)*grid)+.5)/grid;
        vec3 chroma=toYuv(sampleAt(samplePos));chroma.x=toYuv(clean).x;c=fromYuv(chroma);
    }else if(mode==FX_COLOR_MAP){
        float l=dot(clean,vec3(.299,.587,.114));vec3 palette=.5+.5*cos(6.28318*(l*paletteCycles+vec3(0.,.33,.67)+palettePhase));c=mix(clean,palette,paletteMix);
    }else if(mode==FX_BLOCK_ERROR){
        // A decoded-block approximation: wrong block address and quantization, never packet editing.
        vec2 grid=vec2(blockColumns,blockColumns*sourceSize.y/sourceSize.x),block=floor(p*grid);
        if(hash(block+eventSeed)<blockError)p.x=fract(p.x+floor(blockOffset*grid.x)/grid.x);
        c=sampleAt(p);float levels=max(4.,quantLevels*(.75+.25*hash(block+identitySeed)));
        // Exactly bypass quantization at the neutral control value.
        if(quantLevels<256.)c=floor(c*levels+.5)/levels;
    }else if(mode==FX_STREAM_ERROR && streamKind>.5){
        // Receiver-like analog interference, not a simulation of a specific radio.
        // Band width and sample grids are normalized so exports match the viewfinder.
        float band=1.-smoothstep(fpvBandWidth*.25,fpvBandWidth,abs(p.y-fpvBandCenter));
        float row=floor(p.y*480.);
        float tear=(damageHash(vec2(row,grainSeed))-.5)*fpvShift*band;
        vec2 q=p+vec2(tear,0.);
        vec3 signal=toYuv(sampleAt(q));
        vec3 left=toYuv(sampleAt(q-vec2(fpvSoftness,0.)));
        vec3 right=toYuv(sampleAt(q+vec2(fpvSoftness,0.)));
        signal=(signal*2.+left+right)*.25;
        vec2 cell=floor(p*vec2(640.,480.));
        float n=damageHash(cell+vec2(grainSeed,grainSeed*.37))-.5;
        float streak=damageHash(vec2(floor(cell.x/5.),row)+grainSeed+19.);
        float gain=fpvNoise+fpvBurst*band*(.3+.7*streak);
        signal.x+=n*gain;
        vec2 colorNoise=vec2(damageHash(cell+grainSeed+71.),damageHash(cell+grainSeed+137.))-.5;
        if(fpvColorScale>0.){
            // Stable seeded color field moves continuously; luma grain remains fine.
            float size=1.+128.*fpvColorScale*fpvColorScale;
            vec2 cloud=(p+vec2(fpvColorX,fpvColorY))*vec2(640.,480.)/size;
            vec2 broad=vec2(fpvCloud(cloud+mod(identitySeed,32.)),fpvCloud(cloud+mod(identitySeed,32.)+17.))*1.7;
            colorNoise=mix(colorNoise,broad,smoothstep(0.,.3,fpvColorScale));
        }
        signal.yz=signal.yz*(1.-min(.8,gain*.6))+colorNoise*gain*fpvChroma;
        c=fromYuv(signal);
        // Preserve exact neutral output rather than round-tripping RGB through YUV.
        if(fpvNoise+fpvBurst+fpvShift+fpvSoftness<=0.)c=clean;
    }else if(mode==FX_STREAM_ERROR){
        vec2 grid=vec2(streamColumns,streamColumns*sourceSize.y/sourceSize.x),region=floor(p*grid);
        if(hash(region+eventSeed)<streamLoss){vec2 previous=p-vec2(0.,1./grid.y);c=previous.y<0.?vec3(0.):sampleAt(previous)*concealment;}
#ifdef STREAM_MEMORY
        // Compare block centers to bias stale, displaced blocks toward movement.
        if(datamosh>0.){
            vec2 center=(region+.5)/grid;
            float motion=length(sampleAt(center)-texture2D(prior,center).rgb);
            vec2 key=region+vec2(identitySeed,floor(historyClock*.2));
            float retain=damageHash(key);
            vec2 drift=vec2(damageHash(key+13.),damageHash(key+39.))-.5;
            vec2 offset=floor(drift*vec2(6.,3.)+.5)/grid;
            float amount=datamosh*smoothstep(.12,.65,retain)*(.32+.65*smoothstep(.04,.36,motion));
            c=mix(c,texture2D(prior,p+offset).rgb,pow(amount,historyStep));
        }
        if(feedback>0.){
            float angle=.006*feedback*historyStep;
            vec2 q=(p-.5)*(1.-.024*feedback*historyStep);
            q+=angle*vec2(-q.y,q.x);
            vec2 fringe=vec2(.002*feedback,0.);
            vec3 echo=vec3(texture2D(prior,q+.5+fringe).r,texture2D(prior,q+.5).g,
                texture2D(prior,q+.5-fringe).b);
            c=mix(c,echo,pow(.94*feedback,historyStep));
        }
        if(lineDecay>0.){
            float row=floor(p.y*min(sourceSize.y,360.));
            float hold=damageHash(vec2(row+identitySeed,floor(historyClock*.333)));
            float slip=damageHash(vec2(floor(row*.125),identitySeed))-.5;
            vec2 q=p+vec2(slip*.065*lineDecay,0.);
            float fade=lineDecay*.97*smoothstep(.2,.85,hold);
            c=mix(c,texture2D(prior,q).rgb,pow(fade,historyStep));
        }
#endif
    }else if(mode==FX_VHS && transportKind>.5){
        if(transportKind<1.5){
            vec2 grid=max(vec2(1.),sourceSize/16.);vec2 block=floor(p*grid);
            if(hash(block+eventSeed)<transportLoss*.3)p.x=fract(p.x+1./grid.x);
            c=sampleAt(p);float q=mix(256.,16.,transportDamage);c=floor(c*q+.5)/q;
            if(hash(block+identitySeed)<transportDamage*.2)c=sampleAt((block+.5)/grid);
        }else if(transportKind>2.5){
            // Cable impedance reflection, sync disturbance, chroma crosstalk and contact loss.
            p.x+=sin(p.y*45.+trackingPhase)*transportDamage*.014;
            c=sampleAt(p);c=mix(c,sampleAt(p-vec2(.012,0.)),transportDamage*.35);
            vec3 yuv=toYuv(c);
            if(cableKind<.5)yuv.yz=mix(yuv.yz,toYuv(sampleAt(p-vec2(.005,0.))).yz,.65);
            else yuv.z*=1.-transportLoss*.8;
            c=fromYuv(yuv)+(hash(floor(p*sourceSize)+grainSeed)-.5)*transportNoise*.15;
            if(abs(p.y-dropoutPosition)<transportLoss*.12)c*=1.-transportLoss;
        }
    }else if(mode==FX_CRT && transportKind>.5){
        if(transportKind>1.5 && transportKind<2.5){
            // Network degradation is applied to delivery cadence and intermediate resolution.
            // Preserve acquired colors; no synthetic noise layer is added here.
        }else if(transportKind>2.5){
            // Equal pixel pitch makes failed cabinet modules square at every aspect ratio.
            float pitch=max(1.,floor(min(sourceSize.x,sourceSize.y)/mix(180.,36.,transportLoss)));
            vec2 cell=floor(p*sourceSize/pitch);
            vec2 module=floor(cell/8.);
            c=sampleAt((cell+.5)*pitch/sourceSize);
            float failed=step(damageHash(module+identitySeed),transportDamage*.3);
            float flicker=damageHash(module+identitySeed+refreshSeed);
            c*=mix(1.,.08,failed);
            c*=1.-refreshBand*step(flicker,.5);
        }
    }else if(mode==FX_VHS){
        p.x+=trackingOffset+sin(p.y*70.+trackingPhase)*trackingWave;
        if(p.y>dropoutPosition)p.x+=trackingSlip;
        float wear=0.,scar=0.;
        if(tapeDamage>0.){
            float line=floor(p.y*min(480.,sourceSize.y));
            float scratch=damageHash(vec2(line,identitySeed+floor(trackingPhase*3.)));
            float head=1.-smoothstep(.0,.07+.015*sin(trackingPhase),p.y);
            wear=tapeDamage*max(head,smoothstep(.83,.99,scratch));
            scar=damageHash(vec2(floor(p.x*12.),line)+identitySeed);
            p.x+=wear*(scratch-.5)*.16;
        }
        float d=tapeBandwidth*.006;vec3 blurred=(sampleAt(p-vec2(d,0.))+2.*sampleAt(p)+sampleAt(p+vec2(d,0.)))*.25;
        vec3 yc=toYuv(blurred),chroma=toYuv(sampleAt(p-vec2(d*3.,0.)));yc.yz=mix(yc.yz,chroma.yz,tapeBandwidth);c=fromYuv(yc);
        if(abs(p.y-dropoutPosition)<.004+tapeDropout*.03)c=mix(c,vec3(hash(floor(p*sourceSize)+eventSeed)),tapeDropout);
        c+=(hash(floor(p*sourceSize)+grainSeed)-.5)*tapeNoise;
        if(wear>0.){
            float luma=dot(c,vec3(.299,.587,.114));
            c=mix(c,vec3(mix(.45*luma,1.,smoothstep(.52,.85,scar))),wear);
        }
    }else if(mode==FX_CRT){
        p.y=fract(p.y+syncOffset);vec2 d=vec2(convergenceOffset,0.);
        c=vec3(sampleAt(p+d).r,sampleAt(p).g,sampleAt(p-d).b);
        float l=dot(c,vec3(.299,.587,.114));c=mix(c,vec3(.65,1.,.76)*l,phosphorMix);
        c*=1.-scanDepth*(.5+.5*sin(uv.y*scanLines*6.28318));
    }
#ifdef DAMAGE_OVERLAY
    c=pixelDamage(c,uv);
#endif
    gl_FragColor=vec4(clamp(c,0.,1.),1.);
}
