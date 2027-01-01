"""Export the published sRGB classifier and three basis LUTs for the Cognilens photo renderer.
Run python export_color.py path/to/pretrained_models/sRGB path/to/app/src/main/assets/imaging
Requires PyTorch and onnx. Keep the matching upstream license.
"""
from pathlib import Path
import sys, torch
from torch import nn
import onnx

base=Path(sys.argv[1])
out=Path(sys.argv[2])
out.mkdir(exist_ok=True,parents=True)
def load(name):
    return torch.load(base/name,map_location='cpu',weights_only=True)
params=load('classifier.pth')
layers=[nn.Identity()]
for x,y in [(3,16),(16,32),(32,64),(64,128),(128,128)]:
    layers.extend([nn.Conv2d(x,y,3,stride=2,padding=1), nn.LeakyReLU(.2)])
    if x!=128: layers.append(nn.InstanceNorm2d(y,affine=True))
layers.extend([nn.Dropout(.5),nn.Conv2d(128,3,8)])
net=nn.Sequential(*layers)
net.load_state_dict({k.split('.',1)[1]:v for k,v in params.items()})
net.eval()
x=torch.linspace(0,1,3*256*256).view(1,3,256,256)
onnx_file=out/'scene.onnx'
torch.onnx.export(net,x,str(onnx_file),input_names=['image'],output_names=['mix'],opset_version=13)
onnx.checker.check_model(onnx.load(str(onnx_file)))
print('reference',net(x).detach().flatten().tolist())
luts=load('LUTs.pth')
# C,B,G,R order, red is the fastest input axis.
lut=torch.stack([luts[str(i)]['LUT'] for i in range(3)])
assert lut.shape==(3,3,33,33,33)
print('LUT nodes',lut[:, :, 0,0,32],lut[0,:,32,0,0])
lut.contiguous().numpy().astype('<f4').tofile(out/'basis.bin')
