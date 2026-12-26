"""Rebuild the A4 field booklet with ReportLab. No network or FTC hardware required."""
import argparse
import csv
from pathlib import Path

from reportlab.lib.colors import HexColor
from reportlab.lib.pagesizes import A4
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.pdfgen.canvas import Canvas

ROOT = Path(__file__).resolve().parents[1]
W, H = A4
L, R = 36, W-36
WIDTH = R-L
INK, SUB, LINE = "#162529", "#425557", "#B5C3C3"
PAPER, GOLD, TEAL, RED = "#EFF4F2", "#FFCD3B", "#076754", "#A62D39"
WHITE = "#FFFFFF"


class Book:
    def __init__(self, path, fonts):
        for style, name in (("Body","Arial.ttf"), ("Bold","Arial Bold.ttf")):
            pdfmetrics.registerFont(TTFont(style, str(fonts / name)))
        self.pdf = Canvas(str(path), pagesize=A4, invariant=1, pageCompression=1,
                          initialFontName="Body", initialFontSize=10, lang="ru-RU")
        self.pdf.setTitle("Temirobot NEXT • Тренировка T5")
        self.pdf.setAuthor("Temirobot")
        self.pdf.setSubject("Управление, репетиция, проверка с наставником и журнал наблюдений")
        self.sheet = 0
        self.gaps = []
        self.codes = []

    def box(self,x,y,w,h,fill,edge=None):
        g=self.pdf
        g.setFillColor(HexColor(fill))
        if edge:
            g.setLineWidth(.8)
            g.setStrokeColor(HexColor(edge))
        g.rect(x,H-y-h,w,h,fill=1,stroke=int(bool(edge)))

    def rule(self,x,y,w,color=LINE,weight=.65):
        g=self.pdf
        g.setStrokeColor(HexColor(color))
        g.setLineWidth(weight)
        g.line(x,H-y,x+w,H-y)

    def txt(self,x,y,value,pt=10,bold=False,color=INK,w=None,align="left"):
        name="Bold" if bold else "Body"
        width=pdfmetrics.stringWidth(value,name,pt)
        if align=="right": x-=width
        if align=="center": x-=width/2
        if not (L-1<=x and x+width<=R+1 and 18<=y<=H-15) or (w and width>w+.1):
            self.gaps.append((self.sheet, round(x),round(y),round(width,1),w,value))
        missing=set(ord(ch) for ch in value)-set(pdfmetrics.getFont(name).face.charWidths)
        if missing:
            raise ValueError((value,missing))
        self.pdf.setFillColor(HexColor(color))
        self.pdf.setFont(name,pt)
        self.pdf.drawString(x,H-y,value)

    def logo(self):
        # Same local T mark as sim/mark.svg, drawn using vector paths.
        for color,coords in (
            (GOLD,[(20,0),(40,11),(40,33),(20,44),(0,33),(0,11)]),
            (INK,[(6,14),(20,6.3),(34,14),(34,20),(23,14),(23,31.8),
                  (20,33.5),(17,31.8),(17,14),(6,20)]),
            (INK,[(6,24.2),(13,20),(13,26.1),(6,30.2)]),
            (INK,[(34,24.2),(27,20),(27,26.1),(34,30.2)])):
            p=self.pdf.beginPath()
            for i,(x,y) in enumerate(coords):
                (p.lineTo if i else p.moveTo)(L+x*.63,H-25-y*.63)
            p.close()
            self.pdf.setFillColor(HexColor(color))
            self.pdf.drawPath(p,fill=1,stroke=0)

    def header(self,part,title,sub):
        self.sheet+=1
        key=f"p{self.sheet}"
        self.pdf.bookmarkPage(key)
        self.pdf.addOutlineEntry(title,key)
        self.logo()
        self.txt(L+34,44,"TEMIROBOT   /   NEXT",12,True)
        self.txt(R,44,part.upper()+"   /   T5",10,True,TEAL,align="right")
        self.rule(L,64,WIDTH,INK,1)
        self.txt(L,99,title,28,True)
        self.txt(L,120,sub,10.7,False,SUB)

    def section(self,y,label,extra=""):
        self.txt(L,y,label,15,True)
        if extra:
            self.txt(R,y,extra,9.3,True,TEAL,align="right")

    def footer(self,doc):
        self.rule(L,792,WIDTH,INK,.8)
        self.txt(L,811,"FTC  BIOBUZZ    /    2026–27",9,True)
        self.txt(W/2+14,811,"docs/"+doc+".md",9,False,SUB,align="center")
        self.txt(R,811,f"0{self.sheet}   /   04",10,True,TEAL,align="right")
        self.pdf.showPage()

    def note(self,y,line1,line2,danger=False):
        self.box(L,y,WIDTH,48,"#FAEDEF" if danger else PAPER)
        self.box(L,y,4,48,RED if danger else TEAL)
        self.txt(L+14,y+18,line1,11,True,RED if danger else TEAL,WIDTH-26)
        self.txt(L+14,y+35,line2,10,False,INK,WIDTH-26)

    def step(self,n,y,title,sub):
        self.box(L,y-13,21,21,GOLD)
        self.txt(L+10.5,y+2,str(n),11.5,True,align="center")
        self.txt(L+32,y,title,11.4,True)
        self.txt(L+32,y+16,sub,10,False,SUB)

    def drivers(self):
        self.header("Водители","Два геймпада","Начните с Diagnostics → Temirobot DuoCheck. Сверьте на экране READ ONLY и SIM ONLY.")
        self.note(139,"При опасности нажмите STOP на Driver Station.",
                  "B любого игрока отменяет действия обоих. После B отпустите пульты и вместе нажмите A.",True)
        self.section(218,"Сначала выберите режим","Только с наставником")
        for i,(a,b) in enumerate((
            ("DuoCheck","Только расчёт. Можно репетировать все кнопки без моторов и камеры."),
            ("Duo","Реальные приводы. GP1 ведёт шасси, GP2 отвечает за мячи."),
            ("Drive / Manual","Один водитель. В Drive RB разрешает ход. В Manual RB включает сбор."))):
            y=241+20*i
            self.txt(L,y,a,10.4,True,TEAL if not i else INK)
            self.txt(L+100,y,b,10.2)
        self.rule(L,297,WIDTH)
        self.section(324,"Вход в DuoCheck или Duo")
        for i,(a,b) in enumerate((
            ("INIT   /   Назначьте разные геймпады. Оба в нейтрали.",
             "GP2 ← или → меняет раскладку. GP1 ← или → выбирает камеру. Для начала оставьте OFF."),
            ("GP1 нажимает X один раз и отпускает. Проверьте LOCKED.",
             "Между нажатиями отпускайте всё. В INIT кнопка B сбрасывает выбор."),
            ("START   /   Отпустите оба пульта. Дождитесь BOTH_PRESS_A.",
             "Оба удерживают A до подтверждения, затем отпускают. Дождитесь DUO_RUN / CONTROL."))):
            self.step(i+1,350+43*i,a,b)
        self.section(490,"Раскладка Duo","Без автоматического подбора")
        self.box(L,502,WIDTH,24,INK)
        for dx,label in ((10,"Действие"),(308,"Обычная"),(424,"Зеркальная")):
            self.txt(L+dx,518,label,10,True,WHITE)
        for i,(label,a,b) in enumerate((
            ("GP1   Разрешение хода из центра","держать RB","держать LB"),
            ("GP1   Точный режим до 35%","держать LT","держать RT"),
            ("GP1   Левый стик по горизонтали / вертикали","ход / поворот","ход / поворот"),
            ("GP2   Сбор / реверс","RB / LB","LB / RB"),
            ("GP2   Изменить число / подтвердить","← →  /  ↓","← →  /  ↓"),
            ("Оба   Отменить действия","любой B","любой B"))):
            y=526+i*23
            if i%2==0: self.box(L,y,WIDTH,23,PAPER)
            self.txt(L+10,y+15,label,10.2,w=289)
            self.txt(L+308,y+15,a,10.2,True,w=105)
            self.txt(L+424,y+15,b,10.2,True,w=95)
        self.txt(L,686,"Разрешение хода отпущено — запрос колёсам нулевой. Учитывайте выбег.",10.6,True)
        self.txt(L,703,"Мёртвая зона 8%. Максимум 100%. Для точного режима сначала удерживайте бампер.",10.2)
        self.note(726,"Пересчитайте все мячи под контролем, включая вход и пространство снаружи.",
                  "Лимит 4. При 0..4 количество неизвестно. Остановите сбор и проверьте число вручную.")
        self.footer("DRIVERS")

    def rehearsal(self):
        self.header("Репетиция","Проверка без движения","Только Diagnostics → Temirobot DuoCheck. Все действия на этой странице относятся к SIM ONLY.")
        self.note(139,"В Practice → Duo точно такие же кнопки могут включить реальные приводы.",
                  "Назовите режим вслух. Если надписи SIM ONLY нет, нажмите STOP и проверьте выбор.",True)
        self.section(218,"Пять упражнений","Обычная раскладка")
        rows=(
            ("Проверьте, кто держит GP1 и GP2.",
             "В INIT по очереди отклоните левый стик каждого пульта. Отпустите.",
             "У нужной строки меняются X и Y. После возврата видите NEUTRAL. Войдите по листу 1."),
            ("Проверьте ход в точном режиме.",
             "GP1 держит RB из центра, затем LT. Стик вправо до упора на полсекунды. Отпустить RB.",
             "Обе стороны доходят до +0,35. Затем оба нуля. Peak сохраняет максимум за запуск."),
            ("Проверьте ограничение по количеству.",
             "Оба отпускают всё на 0,25 с. GP2 набирает 4 стрелкой →, отпускает и нажимает ↓. Затем RB.",
             "FULL, сбор нулевой. Повторите общее подтверждение A. Введите 0, затем ↓ и отпустите."),
            ("Отличите попытку от результата.",
             "GP2 кратко нажимает RB, отпускает. Оба в нейтрали. Проверьте счётчики и диапазон.",
             "Одна попытка, количество 0..4. По условию виден один мяч. После паузы введите 1 и ↓."),
            ("Проверьте два согласия на виртуальную подачу.",
             "GP1 заранее держит A, GP2 нажимает ↑. Оба отпускают. Снова GP1 держит A, GP2 держит Y.",
             "После CHECK_BALL_AND_RPM нажмите X один раз. Удержание не повторяет ход. Нажмите B."))
        for i,(title,a,b) in enumerate(rows):
            y=249+i*74
            self.step(i+1,y,title,a)
            self.txt(L+32,y+32,b,10,False,TEAL)
            if i<4: self.rule(L+32,y+48,WIDTH-32)
        self.section(617,"Что проверить в конце")
        self.checklist(642,[
            "Отмена B любого игрока убрала команды движения, сбора и вращения.",
            "После STOP следующий запуск требует заново выбрать раскладку и пройти вход.",
            "Повторили с зеркальными бамперами. Правильно назвали ход и реверс."],24)
        self.note(726,"SIM показывает расчёт программы. Обороты, ход заслонки и вылет не измеряются.",
                  "После реального STOP положение серво неизвестно. Перед осмотром отключите питание.")
        self.footer("DRIVERS")

    def checklist(self,y,items,step=24):
        for i,item in enumerate(items):
            self.box(L,y+i*step-9,11,11,WHITE,SUB)
            self.txt(L+22,y+i*step,item,10.2)

    def lines(self,y,items):
        gap=13
        width=(WIDTH-(len(items)-1)*gap)/len(items)
        for i,label in enumerate(items):
            x=L+i*(width+gap)
            self.txt(x,y,label,9.3,True,SUB,w=width)
            self.rule(x,y+23,width,SUB)

    def mentor(self):
        self.header("Наставник","Допуск к отдельной пробе","Каждую отметку ставьте только по факту. Новый узел, сборка или ремонт требуют повторной проверки.")
        self.lines(149,["Дата и код смены","Сборка / профиль","RC / DS / Hub OS","Наставник"])
        self.section(208,"Сначала без питания","01")
        self.checklist(234,[
            "Сохранены рабочая установка, конфигурация, исходники и способ восстановления.",
            "Проверены крепления, кабели, предохранитель, выключатель, ограждения и колёса.",
            "Сверены модели REV и редукторы. AmirRight и frontRight не указывают на разные моторы.",
            "Выделены безопасная зона, защита глаз и ответственный взрослый у выключателя."],22)
        self.section(337,"Чтение и репетиция","02")
        self.checklist(363,[
            "Inspect без мячей. Прочитаны имена и ошибки. Проверен STOP в INIT.",
            "В IntakeCheck, FeederCheck и ShooterCheck записаны фактические показания.",
            "DuoCheck с обоими пультами пройден по листу 2. Проверены отмена и смена режима.",
            "Для камеры сверены имя, слот и возраст кадра. Проверена реакция на потерю изображения."],22)
        self.section(466,"По одному согласованному узлу","03")
        self.checklist(492,[
            "На устойчивом стенде проверены направление, точный ход и остановка Drive.",
            "Без мяча проверены привод сбора, отпускание кнопки и безопасная остановка.",
            "До разрешения подачи наставник проверил механику, безопасный ход и зону испытания.",
            "Если есть допуск к пробе с мячом, работают на ограждённой площадке под наблюдением.",
            "Логи и независимые наблюдения сохранены. Пропуски и неопределённость отмечены."],22)
        self.lines(617,["Проверенный узел","Факт и единицы","Что заблокировано"])
        self.lines(668,["Следующая разрешённая проба","Подпись наставника"])
        self.note(726,"При неожиданном движении, заклинивании или потере управления — сразу STOP.",
                  "При продолжающемся движении взрослый отключает питание. Не трогайте механизм до допуска.",True)
        self.footer("MENTOR")

    def fields(self,y,tuples,height=41):
        gap=12
        width=(WIDTH-(len(tuples)-1)*gap)/len(tuples)
        for i,(key,label) in enumerate(tuples):
            self.codes.append(key)
            x=L+i*(width+gap)
            self.txt(x,y,label,9.8,True,w=width)
            self.txt(x,y+12,key,8.4,False,SUB,w=width)
            self.rule(x,y+height,width,SUB)

    def observer(self):
        self.header("Наблюдатель","Лист одного запуска","Один период и вариант на лист. Пропуск — нет данных. Ноль — проверили, события не было.")
        self.section(153,"Условия пары","AUTO 30 000 мс     /     TELEOP 120 000 мс")
        self.fields(178,[("run","Код Log с DS"),("source","FIELD или SYNTHETIC"),("variant","Вариант A / B"),("session","Смена")])
        self.fields(237,[("pair","Пара"),("driver","Код D01, D02…"),("side","RED / BLUE"),("position","Старт / позиция")])
        self.fields(296,[("battery_band","Группа заряда"),("hive_nectar","В CELL • NECTAR"),("hive_pollen","В CELL • POLLEN"),("window_ms","Окно, мс")])
        self.section(374,"Подбор и выдача","Считайте подтверждённые события")
        self.fields(400,[("pickup_attempts","Попытки подбора"),("pickups_ok","Входы"),("feed_attempts","Попытки выдачи"),("single_feeds","Одиночные выдачи")])
        self.fields(459,[("exits","Вышло мячей"),("hits","Попадания"),("full_cycles","Полные циклы"),("interventions","Вмешательства")])
        self.fields(518,[("jams","Заклинивания"),("false_permits","Ложные разрешения"),("repeat_feeds","Повторы без запроса"),("critical","Критический, 0 / 1")])
        self.section(596,"Завершение","LEAVE только в AUTO")
        self.fields(621,[("leave","LEAVE, 0 / 1"),("park","PARK, 0 / 1"),("alliance_tips","TIP альянса"),("park_ms","Возврат, мс")])
        self.fields(686,[("durations_ms","Полные циклы в мс через |   Например, 8900|11200")])
        self.txt(L,750,"Сверьте run с журналом RC. Внесите в «Журнал → Наблюдатель A/B» после STOP.",10.4,True,TEAL)
        self.txt(L,768,"Разделяйте реальные и синтетические записи. При опасном событии немедленно остановите пробу.",9.8)
        self.footer("EXPERIMENTS")

    def save(self):
        self.drivers()
        self.rehearsal()
        self.mentor()
        self.observer()
        with (ROOT/"data/observer.csv").open(encoding="utf-8") as source:
            heading=next(csv.reader(source))
        if len(set(self.codes))!=len(self.codes) or sorted(self.codes)!=sorted(heading):
            raise ValueError("Incomplete observer form")
        if self.gaps:
            raise ValueError(self.gaps)
        self.pdf.save()
        print("Field book PASS",self.sheet,"pages",len(heading),"CSV fields")


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output",type=Path)
    parser.add_argument("--fonts",type=Path,default=Path("/System/Library/Fonts/Supplemental"))
    opts=parser.parse_args()
    if opts.output.exists():
        parser.error("Choose a new output path")
    Book(opts.output,opts.fonts).save()
