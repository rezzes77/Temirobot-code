"""Predeclared final split from three known renderer families, with all new seeds.

This is a synthetic regression set. It is not a validation set of physical images.
All algorithms receive *the very same converted pixels* including quantization.
"""
from dataclasses import dataclass
import cv2
import numpy as np

from black_challenge import Trial
from black_fresh import Field
from black_indoor import Indoor


@dataclass(frozen=True)
class Converted:
    case: object
    source: str
    gain: float

    def __getattr__(self,key):
        return getattr(self.case,key)

    def frames(self):
        # Simulate changes in exposure. The same nonlinear curve applies to
        # all channels. Reuse one lookup table per clip, not one per frame.
        gamma=1.+.24*(1.-self.gain)
        table=np.rint(255*self.gain*(np.arange(256)/255.)**gamma).clip(0,255).astype(np.uint8)
        for image,truth in self.case.frames():
            yield cv2.LUT(image,table),truth


def independent():
    rng=np.random.default_rng(620044)
    i=0
    for pass_n in range(3):
        for radius_px in (7,8,10,12,15,20):
            for step in (0,4,6,9,12,15):
                order=rng.permutation(3)
                for family in order:
                    for scenario in rng.permutation(["negative","mixed","pair","solo"]):
                        diameter=2*radius_px+int(rng.integers(-1,2))
                        # Prevent identical seed streams, including the known sub-stream offsets.
                        seed=50001717+i
                        common=(i,diameter,step,str(scenario))
                        if family==0:
                            clutter=rng.choice(["flat","slot","gloss","pin","cloth","stripe","sock"])
                            blur=rng.choice([0,0,1,1,3,5])
                            case=Trial("check",*common,str(clutter),int(blur),seed)
                            source="gradient"
                        elif family==1:
                            clutter=rng.choice(["button","cross","slot","ring","fold","stud"])
                            blur=rng.choice([0,0,0,3,3,5])
                            case=Field(*common,str(clutter),int(blur),seed)
                            source="jitter"
                        else:
                            clutter=rng.choice(["buckle","snap","button","fold","shoe","shiny","coin"])
                            blur=rng.choice([0,0,1,1,3,5])
                            light=rng.integers(-121,122)
                            case=Indoor(*common,str(clutter),int(blur),int(light),seed)
                            source="side"
                        yield Converted(case,source,(.84,1.00,1.13)[pass_n])
                        i+=1
