#!/usr/bin/env python3
"""Merge PEFT adapter and convert merged model to llama.cpp F16 GGUF."""
import argparse, subprocess, sys
from pathlib import Path
from peft import PeftModel
from transformers import AutoModelForCausalLM, AutoTokenizer
p=argparse.ArgumentParser(); p.add_argument("--base",required=True); p.add_argument("--adapter",required=True); p.add_argument("--llama-cpp",required=True); p.add_argument("--output",required=True)
a=p.parse_args(); out=Path(a.output).resolve(); merged=out.parent/(out.stem+"-merged")
base=AutoModelForCausalLM.from_pretrained(a.base,torch_dtype="auto",device_map="cpu",trust_remote_code=True)
model=PeftModel.from_pretrained(base,a.adapter).merge_and_unload(); model.save_pretrained(merged,safe_serialization=True)
AutoTokenizer.from_pretrained(a.base,trust_remote_code=True).save_pretrained(merged)
converter=Path(a.llama_cpp)/"convert_hf_to_gguf.py"
if not converter.is_file(): sys.exit(f"Missing converter: {converter}")
subprocess.run([sys.executable,str(converter),str(merged),"--outfile",str(out),"--outtype","f16"],check=True)
print("Created",out,"; quantize separately with llama-quantize ... Q4_K_M")
