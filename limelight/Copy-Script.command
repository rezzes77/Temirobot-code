#!/bin/zsh
set -eu
script="${0:A:h}/black_balls_9.py"
if [[ ! -s "$script" ]]; then
  print 'Поместите рядом с этой командой файл black_balls_9.py из комплекта.'
  exit 1
fi
LC_CTYPE=UTF-8 /usr/bin/pbcopy < "$script"
print 'Скрипт скопирован. Откройте http://limelight.local:5801 и сохраните резервную копию выбранного слота.'
print 'В редактор Python SnapScript слота 0 для BB9.5 вставьте код клавишами ⌘V. Камера пока не изменена.'
