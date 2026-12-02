"""Offline optical regression workbench. It prints only geometry and integrity, never message text."""
from pathlib import Path
import math
import struct
import zlib
import itertools
import json
import cv2
import numpy as np
cv2.setNumThreads(1)
from scipy.optimize import minimize
from reedsolo import RSCodec

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'artifacts' / 'vision'
OUT.mkdir(parents=True, exist_ok=True)
GRIDS = [33, 49, 65, 81, 97]

def order(points):
    p = np.asarray(points, np.float64)
    center = p.mean(axis=0)
    p = p[np.argsort(np.arctan2(p[:, 1]-center[1], p[:, 0]-center[0]))]
    return np.roll(p, -np.argmin(p[:, 1]), axis=0)

def markers(gray):
    _, binary = cv2.threshold(gray, 0, 255, cv2.THRESH_BINARY_INV | cv2.THRESH_OTSU)
    contours, hierarchy = cv2.findContours(binary, cv2.RETR_TREE, cv2.CHAIN_APPROX_SIMPLE)
    found = []
    if hierarchy is None:
        return found
    h = hierarchy[0]
    for i, c in enumerate(contours):
        child = h[i, 2]
        if child < 0 or h[child, 2] < 0:
            continue
        grandchild = h[child, 2]
        area = abs(cv2.contourArea(c))
        if area < 35 or area > gray.size * .06:
            continue
        hole = abs(cv2.contourArea(contours[child])) / area
        dot = abs(cv2.contourArea(contours[grandchild])) / area
        if not (.20 < hole < .78 and .025 < dot < .25):
            continue
        m = cv2.moments(c)
        if m['m00'] == 0:
            continue
        p = np.array([m['m10']/m['m00'], m['m01']/m['m00']])
        radius = math.sqrt(area/math.pi)
        if not any(np.linalg.norm(p-q[0]) < radius for q in found):
            found.append((p, radius))
    return sorted(found, key=lambda item: -item[1])[:16]

def geometry(style, grid, distributed=True):
    pitch = 660 / (grid - 1)
    points = []
    for row in range(grid):
        for col in range(grid):
            x, y = (col-(grid-1)/2)*pitch, (row-(grid-1)/2)*pitch
            if style == 0:
                x += pitch * (.25 if row % 2 == 0 else -.25)
                y *= .93
            elif style == 1:
                x, y = (x-y)/math.sqrt(2), (x+y)/math.sqrt(2)
            elif style == 2:
                y += math.sin(x/75)*pitch*.36
            if x*x+y*y <= 330**2:
                points.append((x+512, y+512))
    p = np.array(points)
    if distributed:
        step = int(len(p)*.61803398875)
        while math.gcd(step, len(p)) != 1:
            step += 1
        p = p[(np.arange(len(p), dtype=np.int64)*step) % len(p)]
    return p.astype(np.float32), pitch

def sample(image, points):
    shape = points.shape[:-1]
    p = points.reshape(-1, 2)
    target_shape=shape if len(shape)>1 else (-1,1)
    result = cv2.remap(image, p[:, 0].astype(np.float32).reshape(target_shape), p[:, 1].astype(np.float32).reshape(target_shape), cv2.INTER_LINEAR, borderMode=cv2.BORDER_CONSTANT, borderValue=255)
    return result.reshape(shape).astype(np.float64)

def offsets(style, pitch):
    h = pitch/2
    zero, one = [], []
    if style == 3:
        for a in [30, 40, 50, 60]:
            x, y = -h+math.cos(math.radians(a))*h, -h+math.sin(math.radians(a))*h
            zero.extend([(x,y),(-x,-y)])
            one.extend([(-x,y),(x,-y)])
    else:
        for t in [.35, .5, .65]:
            x, y = t*h, -h+t*h
            one.extend([(x,y),(-x,-y)])
            zero.extend([(-x,y),(x,-y)])
    return np.array(zero), np.array(one)

def mask(i):
    x = ((i+1)*0x45d9f3b) & 0xffffffff
    x = ((x ^ (x >> 16))*0x45d9f3b) & 0xffffffff
    return (x ^ (x >> 16) ^ 0xa7) & 255

def decode_bits(bits, style, grid, parity):
    raw = np.packbits(bits).tobytes()[:len(bits)//8]
    result = bytearray()
    sizes=[]
    remain=len(raw)
    while remain > parity+8:
        size=min(255, remain); sizes.append(size); remain-=size
    offset=0
    try:
        repaired=0
        for index,size in enumerate(sizes):
            message, corrected, errata = RSCodec(parity, fcr=1, prim=0x12d).decode(raw[offset:offset+size])
            repaired += len(errata)
            for value in message:
                result.append(value ^ mask(len(result)))
            offset+=size
            if index==0 and (result[:4] != b'SGF1' or result[4:8] != bytes([style,GRIDS.index(grid),[24,48,72].index(parity),0])):
                return None
        length=struct.unpack_from('>H',result,32)[0]
        if zlib.crc32(result[:34+length]) != struct.unpack_from('>I',result,34+length)[0]:
            return None
        envelope=bytes(result[34:34+length])
        import hashlib
        count=struct.unpack_from('>H',result,26)[0]
        if count==1 and hashlib.sha256(envelope[:-32]).digest()!=envelope[-32:]:
            return None
        return {'style':style,'grid':grid,'parity':parity,'repaired':repaired,'count':count,'bytes':len(envelope),'id':bytes(result[8:24]).hex()}
    except Exception:
        return None

def read(image, style, grid, mapping=None):
    points,pitch=geometry(style,grid)
    if style < 3:
        pixels=sample(image,points)
        bits=pixels<128
    else:
        zero,one=offsets(style,pitch)
        a=points[:,None,:]+zero[None,:,:]
        b=points[:,None,:]+one[None,:,:]
        if mapping is not None:
            a=mapping(a); b=mapping(b)
        bits=sample(image,b).mean(axis=1)<sample(image,a).mean(axis=1)
    for parity in [24,48,72]:
        result=decode_bits(bits,style,grid,parity)
        if result:
            return result
    return None

def basis(points):
    p=(points-512)/420
    f=(p[...,0]**2+p[...,1]**2-1)[...,None]
    return np.concatenate([f*np.stack([np.ones_like(p[...,0]),p[...,0],p[...,1]],axis=-1),(p[...,0]*p[...,1])[...,None]],axis=-1)

def make_mapping(parameters):
    c=np.asarray(parameters).reshape(4,2)
    return lambda p: p + basis(p) @ c

def ring_seed(image):
    _,binary=cv2.threshold(image,0,255,cv2.THRESH_BINARY_INV|cv2.THRESH_OTSU)
    contours,_=cv2.findContours(binary,cv2.RETR_LIST,cv2.CHAIN_APPROX_NONE)
    choices=[]
    for contour in contours:
        if len(contour)<100 or not 550000 < abs(cv2.contourArea(contour)) < 850000:
            continue
        center,axes,angle=cv2.fitEllipse(contour)
        if max(abs(np.array(center)-512))>45 or not (850<min(axes)<max(axes)<1050):
            continue
        choices.append((abs(np.mean(axes)-944),center,axes,angle))
    if not choices:
        return np.zeros(8)
    _,center,axes,angle=min(choices)
    a=math.radians(angle)
    rotation=np.array([[math.cos(a),-math.sin(a)],[math.sin(a),math.cos(a)]])
    affine=rotation@np.diag(np.array(axes)/944)@rotation.T
    f=(472/420)**2-1
    coefficients=np.vstack([(np.array(center)-512)/f, ((affine-np.eye(2))*420/f).T])
    print('ring',np.round(center,3).tolist(),np.round(axes,3).tolist(),round(angle,3),'seed',np.round(coefficients,3).tolist())
    return np.vstack([coefficients,[0,0]]).flatten()

def registration(image, grid, seed):
    cells,pitch=geometry(3,grid,False)
    cells=cells[np.sum((cells-512)**2,axis=1)<295**2][::max(1,len(cells)//700)]
    h=pitch/2
    dark_offsets=np.array([[0,-h],[h,0],[0,h],[-h,0]])
    white_offsets=np.array([[0,0],[-h,-h],[h,-h],[h,h],[-h,h]])
    dark=cells[:,None,:]+dark_offsets
    white=cells[:,None,:]+white_offsets
    bd,bw=basis(dark),basis(white)
    def objective(parameters):
        c=np.asarray(parameters).reshape(4,2)
        darkness=sample(image,dark+bd@c).mean(axis=1)
        whiteness=sample(image,white+bw@c).mean(axis=1)
        return -np.mean(whiteness-darkness)
    best=min([np.zeros(8),seed,seed*.5,seed*1.5],key=objective)
    simplex=np.vstack([best]+[best+np.eye(8)[i]*pitch*.12 for i in range(8)])
    fit=minimize(objective,best,method='Nelder-Mead',options={'maxiter':1000,'xatol':.03,'fatol':.01,'initial_simplex':simplex})
    print('grid',grid,'score',round(-objective(np.zeros(8)),2),'seed',round(-objective(best),2),'fit',round(-fit.fun,2),'coef',np.round(fit.x,2).tolist())
    return fit.x

def local_refinement(image, grid, mapping):
    from scipy.interpolate import RegularGridInterpolator
    cells,pitch=geometry(3,grid,False)
    h=pitch/2
    dark_offsets=np.array([[0,-h],[h,0],[0,h],[-h,0]])
    white_offsets=np.array([[0,0],[-h,-h],[h,-h],[h,h],[-h,h]])
    axis=np.linspace(182,842,17)
    field=np.zeros((len(axis),len(axis),2))
    for row,y in enumerate(axis):
        for col,x in enumerate(axis):
            patch=cells[(np.abs(cells[:,0]-x)<pitch*2.5)&(np.abs(cells[:,1]-y)<pitch*2.5)]
            if len(patch)<4:
                field[row,col]=np.nan
                continue
            d=mapping(patch[:,None,:]+dark_offsets)
            w=mapping(patch[:,None,:]+white_offsets)
            shifts=np.array(list(itertools.product(np.arange(-pitch*.28,pitch*.28+.1,.5),repeat=2)))
            best=np.zeros(2);best_score=-float('inf')
            for shift in shifts:
                score=(sample(image,w+shift).mean()-sample(image,d+shift).mean())-.3*np.dot(shift,shift)
                if score>best_score:best_score=score;best=shift
            for dx in [-.25,0,.25]:
                for dy in [-.25,0,.25]:
                    shift=best+np.array([dx,dy])
                    score=(sample(image,w+shift).mean()-sample(image,d+shift).mean())-.3*np.dot(shift,shift)
                    if score>best_score:best_score=score;best=shift
            field[row,col]=best
    valid=np.argwhere(np.isfinite(field[...,0]))
    for row,col in np.argwhere(~np.isfinite(field[...,0])):
        nearest=valid[np.argmin(np.sum((valid-[row,col])**2,axis=1))]
        field[row,col]=field[tuple(nearest)]
    field=cv2.GaussianBlur(field,(3,3),.65)
    interpolator=RegularGridInterpolator((axis,axis),field,bounds_error=False,fill_value=None)
    def corrected(points):
        shape=points.shape
        delta=interpolator(points.reshape(-1,2)[:,::-1]).reshape(shape)
        return mapping(points)+delta
    return corrected

def analyze(path):
    image=cv2.imread(str(path),cv2.IMREAD_GRAYSCALE)
    factor=min(1,1600/max(image.shape))
    small=cv2.resize(image,None,fx=factor,fy=factor,interpolation=cv2.INTER_AREA)
    candidates=markers(small)
    print(path.name,'shape',image.shape,'markers',[(np.round(p,1).tolist(),round(r,1)) for p,r in candidates])
    target=np.float32([[512,92],[932,512],[512,932],[92,512]])
    groups=sorted(itertools.combinations(candidates,4),key=lambda group:-cv2.contourArea(order([x[0] for x in group]).astype(np.float32)))[:3]
    for group_index,group in enumerate(groups):
        points=order([x[0]/factor for x in group]).astype(np.float32)
        transform=cv2.getPerspectiveTransform(points,target)
        warped=cv2.warpPerspective(image,transform,(1024,1024),borderValue=255)
        cv2.imwrite(str(OUT/f'{path.stem}-warped-{group_index}.png'),warped)
        for rotation in range(4):
            frame=np.ascontiguousarray(np.rot90(warped,-rotation))
            for style in [3,4]:
                for grid in [49,65,81,97]:
                    result=read(frame,style,grid)
                    if result:
                        print('DIRECT',result);return result
        if group_index>0:
            continue
        seed=ring_seed(warped)
        for grid in [49,65,81,97]:
            parameters=registration(warped,grid,seed)
            mapping=make_mapping(parameters)
            for style in [3,4]:
                result=read(warped,style,grid,mapping)
                if result:
                    print('REGISTERED',result)
                    (OUT/f'{path.stem}-result.json').write_text(json.dumps(result))
                    return result
            if grid==49:
                print('refining local mesh',path.name,flush=True)
                local=local_refinement(warped,grid,mapping)
                for style in [3,4]:
                    result=read(warped,style,grid,local)
                    if result:
                        print('LOCAL',result)
                        (OUT/f'{path.stem}-result.json').write_text(json.dumps(result))
                        return result
    print('FAILED',path.name)

if __name__=='__main__':
    import sys
    paths=[Path(p) for p in sys.argv[1:]] or list((ROOT/'app/src/androidTest/assets/real-captures').glob('*.png'))
    for path in paths:
        analyze(path)
