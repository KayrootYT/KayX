# KayX QLoRA training

Train a KayX-specific Qwen3-1.7B adapter on a CUDA cloud GPU. Android inference remains offline.

## Setup

Use Python 3.10+ and a CUDA GPU (16 GB VRAM recommended for comfortable training).

```bash
pip install -r requirements.txt
huggingface-cli login
```

Accept upstream model terms where required. Never commit access tokens.

## Dataset

One JSON object per line with `instruction` and `response`. Use varied Hindi, Hinglish and English. Do not include private documents, passwords, phone numbers or real personal data. Keep destructive actions confirmation-first.

## Train

```bash
python train_qlora.py --dataset data/kayx_seed.jsonl --output outputs/kayx-qwen3-1.7b-lora
```

The script saves a PEFT adapter, not a standalone model.

## Export

```bash
python export_gguf.py --base Qwen/Qwen3-1.7B --adapter outputs/kayx-qwen3-1.7b-lora --llama-cpp ./llama.cpp --output outputs/kayx-qwen3-1.7b-f16.gguf
./llama.cpp/build/bin/llama-quantize outputs/kayx-qwen3-1.7b-f16.gguf outputs/kayx-qwen3-1.7b-Q4_K_M.gguf Q4_K_M
```

Validate with the exact llama.cpp runtime version shipped by KayX. Compare the in-app Hindi benchmark before and after training; also review action safety manually.
