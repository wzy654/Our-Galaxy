import argparse, os, json, random, time, uuid
from pathlib import Path
from datetime import datetime, timedelta, timezone
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[1] / ".local"
OUT = ROOT / "seed-scenes"
BASE = "http://127.0.0.1:8080/api"

# Original, procedurally drawn landscape illustrations for the local demo only.
palettes = [
    ("#425b92","#ffd59c","#536f87","#344b68","#192d47","#ffdc9f","lake"),
    ("#8e829f","#f7c9a9","#766c83","#4d526b","#293951","#ffdfb1","town"),
    ("#344f86","#f8a78a","#66729a","#425778","#202e4d","#ffcd9c","city"),
    ("#486f99","#f5d5a5","#8190a2","#596984","#303e59","#ffdf9f","hills"),
    ("#607491","#f6b59b","#8c8290","#58586e","#30364f","#ffdbac","town"),
    ("#456f9d","#f3d4b3","#8096a5","#536b82","#253f5a","#ffe1a9","mountains"),
    ("#398fa5","#f6c6a1","#6798a2","#39778c","#23546f","#ffe2ad","sea"),
    ("#7889a7","#ffd0a1","#8c8398","#576880","#303d59","#ffdc9f","lake"),
    ("#536a9f","#f5c2a6","#8190ab","#4f6685","#273957","#ffe0b0","mountains"),
    ("#302e66","#dc91a0","#66618b","#393b69","#202a47","#ffe5bc","night"),
    ("#8a768e","#ffd0ac","#84778a","#55566e","#30374e","#ffe0b0","town"),
    ("#4297ab","#ffd4a3","#779ba3","#487d91","#25546f","#ffe6af","sea"),
]
def rgb(c):
    return tuple(int(c[i:i+2], 16) for i in (1,3,5))
def mix(a,b,t):
    return tuple(round(x+(y-x)*t) for x,y in zip(a,b))
def scene(index):
    OUT.mkdir(parents=True, exist_ok=True)
    dest = OUT / f"scene-{index:02d}.jpg"
    if dest.exists(): return dest
    r = random.Random(8401+index)
    top, horizon, far, mid, near, sun, kind = palettes[index]
    top,horizon,far,mid,near,sun = map(rgb,(top,horizon,far,mid,near,sun))
    w,h=900,600
    im=Image.new("RGB",(w,h))
    d=ImageDraw.Draw(im)
    for y in range(h):
        t=min(1,y/325)
        c=mix(top,horizon,t**1.25) if y<340 else mix(mid,near,(y-340)/260)
        d.line((0,y,w,y),fill=c)
    # Diffuse sun and thin atmospheric clouds.
    sx,sy=r.randint(490,730),r.randint(105,185)
    glow=Image.new("RGBA",im.size)
    gd=ImageDraw.Draw(glow)
    for radius in range(100,0,-3):
        gd.ellipse((sx-radius,sy-radius,sx+radius,sy+radius),fill=(*sun,int(5+24*(1-radius/100))))
    im=Image.alpha_composite(im.convert("RGBA"),glow.filter(ImageFilter.GaussianBlur(13))).convert("RGB")
    d=ImageDraw.Draw(im)
    radius=r.randint(26,43)
    d.ellipse((sx-radius,sy-radius,sx+radius,sy+radius),fill=sun)
    for _ in range(38):
        y=r.randint(45,263); x=r.randint(-80,860); length=r.randint(20,135)
        d.line((x,y,x+length,y-r.randint(0,4)),fill=mix(top,horizon,min(.94,y/300)),width=r.randint(1,3))
    if kind=="night":
        for _ in range(145):
            x,y=r.randrange(w),r.randrange(230)
            d.point((x,y),fill=mix(horizon,sun,r.random()))
    # Each mountain layer uses a different ridge profile.
    for layer,col,base,amp in [(0,far,305,34),(1,mid,346,52),(2,near,395,47)]:
        phase=r.random()*6
        ridge=[]
        for x in range(-10,w+20,8):
            v=math.sin(x/95+phase)*.53+math.sin(x/43+phase*2)*.25+math.sin(x/20+phase)*.12
            ridge.append((x,round(base+amp*v+r.uniform(-3,3))))
        d.polygon(ridge+[(w+20,h),(-10,h)],fill=col)
        if kind=="mountains" and layer==0:
            for x,y in ridge[2:-2:4]:
                if y<base-12:
                    d.polygon([(x-14,y+12),(x,y),(x+15,y+10),(x+4,y+7)],fill=mix(col,sun,.53))
    if kind in ("lake","sea"):
        water=mix(mid,top,.42)
        d.rectangle((0,392,w,h),fill=water)
        for _ in range(950):
            y=r.randint(395,599); x=r.randint(-30,w); size=r.randint(3,36)*(y-365)/170
            reflection=abs(x-sx)<(y-330)*.39
            color=mix(water,sun,r.uniform(.15,.7)) if reflection else mix(water,horizon,r.uniform(.02,.29))
            d.line((x,y,x+size,y),fill=color,width=1 if y<490 else 2)
    if kind in ("town","city","night"):
        for x in range(-12,w,25 if kind=="town" else 19):
            width=r.randint(18,34)
            height=r.randint(20,55) if kind=="town" else r.randint(42,130)
            y=422-height
            col=mix(near,mid,r.uniform(.12,.7))
            d.rectangle((x,y,x+width,425),fill=col)
            if kind=="town":
                d.polygon([(x-3,y+2),(x+width//2,y-11),(x+width+3,y+2)],fill=near)
            for yy in range(y+8,416,11):
                for xx in range(x+5,x+width-3,8):
                    if r.random()<.61: d.rectangle((xx,yy,xx+2,yy+3),fill=mix(col,sun,r.uniform(.38,.86)))
    if kind not in ("city","night"):
        # Foreground trees frame the scene.
        for side in (0,1):
            for _ in range(18):
                x=r.randint(-10,145) if side==0 else r.randint(755,910)
                y=r.randint(452,635); height=r.randint(16,54)
                col=mix(near,(13,32,41),r.uniform(.08,.42))
                d.line((x,y,x,y-height),fill=col,width=2)
                d.polygon([(x,y-height),(x-height*.29,y-4),(x+height*.29,y-4)],fill=col)
    # Fine paper grain, intentionally subtle.
    for _ in range(24000):
        x,y=r.randrange(w),r.randrange(h)
        c=im.getpixel((x,y)); delta=r.choice((-7,-4,4,7))
        d.point((x,y),fill=tuple(max(0,min(255,v+delta)) for v in c))
    im.save(dest,quality=91,subsampling=0)
    return dest

def call(path, token=None, body=None, file=None):
    headers={}
    if token: headers["Authorization"]="Bearer "+token
    data=None
    if file:
        boundary="----Seed"+uuid.uuid4().hex
        headers["Content-Type"]="multipart/form-data; boundary="+boundary
        data=(("--"+boundary+'\r\nContent-Disposition: form-data; name="file"; filename="landscape.jpg"\r\nContent-Type: image/jpeg\r\n\r\n').encode()
              +file.read_bytes()+("\r\n--"+boundary+"--\r\n").encode())
    elif body is not None:
        headers["Content-Type"]="application/json; charset=utf-8"
        data=json.dumps(body,ensure_ascii=False).encode()
    try:
        with urlopen(Request(BASE+path,data=data,headers=headers),timeout=35) as response:
            result=json.load(response)
    except HTTPError as err:
        raise RuntimeError(path+" returned "+str(err.code)+" "+err.read().decode("utf8","replace")[:300]) from None
    if result["code"]!=0: raise RuntimeError(path+" failed: "+result["message"])
    return result["data"]

def login(email,password):
    return call("/auth/login",body={"email":email,"password":password})["token"]

memories=[
 ("西湖边的第一张合影","2023-05-20","杭州 · 西湖",30.2741,120.1551,"湖面浮着薄雾，我们绕湖走了很久。傍晚的光落在水面上，第一次约好每年去一个新地方。",["第一次","湖边","旅行"],"GOLDEN"),
 ("平江路的雨","2023-09-16","苏州 · 平江路",31.2989,120.5853,"雨落在青石板上，我们躲进小店喝热茶，等到船从桥洞下缓缓经过。",["雨天","古镇"],"ROSE"),
 ("外滩的夜色","2024-01-01","上海 · 外滩",31.2304,121.4737,"新年的第一晚，黄浦江两岸亮起灯。我们在人群里牵着手，拍下了第一张跨年照片。",["跨年","夜景"],"BLUE"),
 ("长城上的风","2024-04-06","北京 · 长城之旅",39.9042,116.4074,"清早出发爬上长城，风很大，远山一层叠一层。回来后还念叨着那碗热面。",["春天","徒步"],"CLASSIC"),
 ("锦里慢时光","2024-10-04","成都 · 锦里",30.5728,104.0668,"灯笼亮起来时，我们尝了好多小吃。晚饭后在街巷里散步，把辣得直喝水的样子也记下了。",["美食","夜游"],"ROSE"),
 ("洱海清晨","2025-02-12","大理 · 洱海",25.6065,100.2676,"迎着晨风沿海边骑车，远山倒映在蓝色湖面。我们停下来听浪，什么都不用赶。",["骑行","湖边","旅行"],"BLUE"),
 ("鼓浪屿的海风","2025-06-08","厦门 · 鼓浪屿",24.4798,118.0894,"坐轮渡上岛，沿着小巷寻找老房子。海风吹过来，我们分着吃了一份花生汤。",["海边","夏天"],"GOLDEN"),
 ("又见西湖","2025-10-18","杭州 · 西湖",30.2741,120.1551,"再次回到西湖，树叶已经变成金色。我们在同一个位置合影，看看这一年有什么变化。",["纪念日","秋天"],"GOLDEN"),
 ("苍山下的约定","2026-03-22","大理 · 洱海",25.6065,100.2676,"第二次来到洱海，我们把去年没骑完的路线走完。夕阳落下前，约好以后还要一起出发。",["重游","骑行"],"BLUE"),
 ("浦江星光","2026-08-15","上海 · 外滩",31.2304,121.4737,"夏夜沿江散步，灯光映在江面。我们买了两杯饮料，坐着看天色慢慢变深。",["夜景","重游"],"ROSE"),
 ("苏州河边的午后","2026-11-09","苏州 · 平江路",31.2989,120.5853,"重游古街，桂花香从巷口飘来。我们挑了两张明信片，准备写给未来的自己。",["重游","明信片"],"CLASSIC"),
 ("海岛冬日","2026-12-12","厦门 · 鼓浪屿",24.4798,118.0894,"冬天的海边依然明亮，我们在沙滩上写下日期。回程的渡轮上，窗外的灯一盏盏亮起。",["海边","纪念"],"GOLDEN"),
]

def main():
    owner=login(os.environ["DEMO_EMAIL"],os.environ["DEMO_PASSWORD"])
    partner_email=os.environ["DEMO_PARTNER_EMAIL"]
    partner_password=os.environ["DEMO_PARTNER_PASSWORD"]
    space=call("/spaces/current",owner)
    if space and space["name"]!="星屿旅行手记 · 联调":
        raise RuntimeError("Account already has a different space; no changes made")
    if not space:
        space=call("/spaces",owner,{"name":"星屿旅行手记 · 联调","anniversaryDate":"2023-05-20",
            "description":"联调示例空间，收集一起出发、重游与寄往未来的故事。"})
    try:
        partner=login(partner_email,partner_password)
    except RuntimeError as err:
        if "401" not in str(err): raise
        call("/auth/register",body={"email":partner_email,"password":partner_password,"nickname":"星屿联调伴侣"})
        partner=login(partner_email,partner_password)
    pspace=call("/spaces/current",partner)
    if not pspace:
        invitation=call("/spaces/invitations",owner,{})
        call("/spaces/join",partner,{"code":invitation["code"]})
    elif pspace["id"]!=space["id"]:
        raise RuntimeError("Demo partner belongs to another space")
    stars=call("/memories/stars",owner)
    titles={s["title"] for s in stars}
    for i,(title,day,place,lat,lon,content,tags,star) in enumerate(memories):
        if title in titles: continue
        image=scene(i)
        file=call("/files",owner,file=image)
        call("/memories",owner,{"title":title,"eventDate":day,"locationName":place,
            "latitude":lat,"longitude":lon,"content":content,"tags":["联调示例"]+tags,
            "starType":star,"mediaFileIds":[file["id"]]})
        print("Memory",i+1,"created",flush=True)
    mailbox=call("/capsules",owner)["items"]
    existing={x["title"] for x in mailbox}
    def seal(title,content,recipient,delay,joint=False):
        if title in existing:
            return next(x for x in mailbox if x["title"]==title)
        result=call("/capsules",owner,{"title":title,"content":content,"recipient":recipient,
            "jointOpening":joint,"openAt":(datetime.now(timezone.utc)+timedelta(seconds=delay)).isoformat()})
        existing.add(title)
        return result
    ready=seal("给今天的自己 · 联调","今天也走到了这里，记得为自己鼓掌。","SELF",3)
    shared=seal("我们走过的路 · 联调","从西湖到洱海，每一段同行都值得记住。","BOTH",3)
    joint=seal("一起拆开的约定 · 联调","两个人确认后，就能一起读到这封信。","BOTH",3,True)
    seal("下一次一起出发 · 联调","下次旅行，愿我们继续把平凡的日子过成星光。","BOTH",86400*30,True)
    seal("寄给伴侣的信 · 联调","谢谢你陪我走过这些路。等你读到这封信时，我们再约一次旅行。","PARTNER",86400*7)
    time.sleep(4)
    if not shared.get("openedAt"):
        call("/capsules/"+str(shared["id"])+"/open",owner,{})
    call("/capsules/"+str(joint["id"])+"/open",owner,{})
    replies=call("/capsules",partner)["items"]
    if not any(x.get("replyToId")==shared["id"] for x in replies):
        call("/capsules",partner,{"title":"回信 · 下一站","content":"下一站我们去看海，继续写下新的故事。",
            "recipient":"BOTH","replyToId":shared["id"],"openAt":(datetime.now(timezone.utc)+timedelta(days=2)).isoformat()})
    print("Done. Memories:",len(call("/memories/stars",owner)),
          "Capsules:",len(call("/capsules",owner)["items"]),flush=True)

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Populate a dedicated local demo space.")
    parser.add_argument("--apply", action="store_true", help="Create demo data through the local API.")
    args = parser.parse_args()
    if not args.apply:
        print(f"Dry run: {len(memories)} memories, 6 capsules and a demo partner. Use --apply to create them.")
    else:
        required = ("DEMO_EMAIL", "DEMO_PASSWORD", "DEMO_PARTNER_EMAIL", "DEMO_PARTNER_PASSWORD")
        if any(not os.environ.get(key) for key in required):
            parser.error("Set all four DEMO_* account environment variables before using --apply.")
        main()
