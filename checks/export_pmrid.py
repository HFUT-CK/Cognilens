"""Convert MegEngine/PMRID, revision 8ebb9e8e96559881dee957f34243933c5beb77dd, Apache-2.0.
python export_pmrid.py path/to/PMRID app/src/main/assets/imaging path/to/test-fixture
No network access needed. Uses the upstream PyTorch Network and its published parameters.
"""
from pathlib import Path
import sys
import numpy as np
import torch
import onnx

src,dst,fixture=map(Path,sys.argv[1:4])
sys.path.insert(0,str(src.resolve()))
from models.net_torch import Network

torch.set_num_threads(2)
net=Network()
state=torch.load(src/'models/torch_pretrained.ckp',map_location='cpu',weights_only=True)
print('checkpoint keys',list(state)[:4])
net.load_state_dict(state, strict=True)
net.eval()
side=192
# Identical deterministic four-plane input for OpenCV Java inference checks.
x=((torch.arange(4*side*side,dtype=torch.int32)*17+3)%113).float().view(1,4,side,side)*.25+1.0
dst.mkdir(exist_ok=True,parents=True)
fixture.mkdir(exist_ok=True,parents=True)
model=dst/'pmrid.onnx'
with torch.no_grad():
    out=net(x)
    out.numpy().astype('<f4').tofile(fixture/'pmrid-reference.f32')
    torch.onnx.export(net,x,str(model),input_names=['raw'],output_names=['clean'],opset_version=12)
onnx.checker.check_model(onnx.load(str(model)))
print('export',out.shape,model.stat().st_size,float(out.mean()))
