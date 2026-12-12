import unittest
import hashlib
import numpy as np
from PIL import Image
from prepare_portrait import saturation_image, PAL, IDS, ROOT

class SamplePhotoPreparationTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.path=ROOT/'artwork/source/user-portrait.png'
        cls.source=Image.open(cls.path).convert('RGB')
        cls.image,cls.indices=saturation_image(cls.source,1.0)
    def test_source_is_designated_replacement(self):
        self.assertEqual('a89644229f83a76d8e6b5d98b6325974216979e0a03014024599fe32fc284bf3',hashlib.sha256(self.path.read_bytes()).hexdigest())
        self.assertEqual((533,400),self.source.size)
    def test_exact_generated_preview(self):
        expected=np.asarray(Image.open(ROOT/'artwork/generated/portrait-6color.png').convert('RGB'))
        self.assertTrue(np.array_equal(expected,PAL[self.indices]))
        self.assertEqual((ROOT/'artwork/generated/portrait-6color.ids').read_bytes(),IDS[self.indices].tobytes())
    def test_six_palette_and_dimensions(self):
        self.assertEqual((240,240),self.indices.shape)
        self.assertEqual(set(range(6)),set(self.indices.ravel()))
    def test_aspect_preserving_fit_white_letterbox(self):
        expected=self.source.resize((240,180),Image.Resampling.LANCZOS)
        self.assertTrue(np.array_equal(np.asarray(expected),np.asarray(self.image)[30:210,:,:]))
        self.assertTrue((np.asarray(self.image)[:30,:,:]==255).all())
        self.assertTrue((np.asarray(self.image)[210:,:,:]==255).all())
    def test_deterministic_and_source_unchanged(self):
        before=self.source.tobytes()
        _,again=saturation_image(self.source,1.0)
        self.assertTrue(np.array_equal(self.indices,again))
        self.assertEqual(before,self.source.tobytes())
    def test_grayscale_not_recolored_by_saturation(self):
        source=Image.new('RGB',(16,16),(120,120,120))
        _,a=saturation_image(source,1.0)
        _,b=saturation_image(source,1.8)
        self.assertTrue(np.array_equal(a,b))
    def test_transparency_composites_white(self):
        _,indices=saturation_image(Image.new('RGBA',(16,16),(0,0,0,0)),1.0)
        self.assertEqual({1},set(indices.ravel()))

if __name__=='__main__':unittest.main()
