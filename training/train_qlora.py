#!/usr/bin/env python3
"""KayX QLoRA fine-tuning for Qwen3-1.7B; cloud CUDA GPU only."""
import argparse, torch
from datasets import load_dataset
from transformers import AutoModelForCausalLM, AutoTokenizer, BitsAndBytesConfig
from peft import LoraConfig
from trl import SFTConfig, SFTTrainer
p=argparse.ArgumentParser()
p.add_argument("--base",default="Qwen/Qwen3-1.7B"); p.add_argument("--dataset",required=True); p.add_argument("--output",required=True)
p.add_argument("--epochs",type=float,default=2.0); p.add_argument("--seq-len",type=int,default=1024); p.add_argument("--batch",type=int,default=1); p.add_argument("--grad-accum",type=int,default=8)
a=p.parse_args()
if not torch.cuda.is_available(): raise SystemExit("CUDA GPU required; do not train on Android/CPU.")
dtype=torch.bfloat16 if torch.cuda.is_bf16_supported() else torch.float16
bnb=BitsAndBytesConfig(load_in_4bit=True,bnb_4bit_quant_type="nf4",bnb_4bit_compute_dtype=dtype,bnb_4bit_use_double_quant=True)
tok=AutoTokenizer.from_pretrained(a.base,trust_remote_code=True)
if tok.pad_token is None: tok.pad_token=tok.eos_token
model=AutoModelForCausalLM.from_pretrained(a.base,quantization_config=bnb,device_map="auto",trust_remote_code=True)
model.config.use_cache=False; model.gradient_checkpointing_enable()
data=load_dataset("json",data_files=a.dataset,split="train")
def fmt(row):
 m=[{"role":"system","content":"You are KayX, a safe offline Android file assistant. Understand Hindi, Hinglish and English. Never claim a file operation is complete before confirmation. Ask when targets are ambiguous."},{"role":"user","content":row["instruction"]},{"role":"assistant","content":row["response"]}]
 return {"text":tok.apply_chat_template(m,tokenize=False,add_generation_prompt=False)}
data=data.map(fmt,remove_columns=data.column_names)
lora=LoraConfig(r=16,lora_alpha=32,lora_dropout=0.05,bias="none",task_type="CAUSAL_LM",target_modules=["q_proj","k_proj","v_proj","o_proj","gate_proj","up_proj","down_proj"])
cfg=SFTConfig(output_dir=a.output,num_train_epochs=a.epochs,per_device_train_batch_size=a.batch,gradient_accumulation_steps=a.grad_accum,learning_rate=2e-4,logging_steps=10,save_strategy="epoch",bf16=torch.cuda.is_bf16_supported(),fp16=not torch.cuda.is_bf16_supported(),max_length=a.seq_len,packing=False,gradient_checkpointing=True,optim="paged_adamw_8bit",report_to="none")
trainer=SFTTrainer(model=model,args=cfg,train_dataset=data,peft_config=lora,processing_class=tok)
trainer.train(); trainer.save_model(a.output); tok.save_pretrained(a.output)
print("Saved KayX LoRA adapter:",a.output)
