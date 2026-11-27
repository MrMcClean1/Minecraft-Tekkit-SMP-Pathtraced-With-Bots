#!/usr/bin/env python3
"""LoRA fine-tune of Qwen3.5-4B (the bots' model) on the game's planner data, with Unsloth.

Only the language layers get a LoRA adapter (the vision part is left alone, so the bot-eye pictures still work), and
only the answers are learned (the situation and options are what the game sends; the loss is on the reply).

  venv\\Scripts\\python train.py --data data\\planner-train.jsonl --out runs\\planner-v1 [--epochs 2]

Leaves runs/<name>/adapter (PEFT safetensors) for export.py. Run with nothing else on the graphics card
(stop the Ollama models first: ollama stop qwen3.5:4b).
"""
import argparse, json, os, random


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default=os.path.join(os.path.dirname(__file__), "..", "..", "..", "training", "base", "Qwen3.5-4B"))
    ap.add_argument("--data", nargs="+", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--epochs", type=float, default=2)
    ap.add_argument("--lr", type=float, default=2e-4)
    ap.add_argument("--rank", type=int, default=16)
    ap.add_argument("--batch", type=int, default=4)
    ap.add_argument("--accum", type=int, default=4)
    ap.add_argument("--maxlen", type=int, default=1536)
    a = ap.parse_args()

    from unsloth import FastModel  # first, so it can patch transformers
    from unsloth.chat_templates import train_on_responses_only
    from datasets import Dataset
    from trl import SFTTrainer, SFTConfig

    model, proc = FastModel.from_pretrained(a.base, max_seq_length=a.maxlen, load_in_4bit=False, dtype=None, full_finetuning=False)
    tok = getattr(proc, "tokenizer", proc)
    model = FastModel.get_peft_model(
        model, r=a.rank, lora_alpha=a.rank, lora_dropout=0, bias="none", random_state=7,
        finetune_vision_layers=False, finetune_language_layers=True, finetune_attention_modules=True, finetune_mlp_modules=True,
        use_gradient_checkpointing="unsloth")

    rows = []
    for p in a.data:
        rows += [json.loads(l) for l in open(p, encoding="utf-8")]
    random.Random(7).shuffle(rows)

    def render(msgs):
        # no thinking: the game asks with think off, and Qwen's template then writes an empty think block
        try: return tok.apply_chat_template(msgs, tokenize=False, enable_thinking=False)
        except TypeError: return tok.apply_chat_template(msgs, tokenize=False)

    ds = Dataset.from_list([{"text": render(r["messages"])} for r in rows])
    print(ds[0]["text"][-600:])
    trainer = SFTTrainer(
        model=model, tokenizer=tok, train_dataset=ds,
        args=SFTConfig(dataset_text_field="text", max_seq_length=a.maxlen, per_device_train_batch_size=a.batch,
                       gradient_accumulation_steps=a.accum, num_train_epochs=a.epochs, learning_rate=a.lr, warmup_ratio=0.03,
                       lr_scheduler_type="cosine", logging_steps=10, save_strategy="no", bf16=True, optim="adamw_8bit",
                       weight_decay=0.01, seed=7, output_dir=os.path.join(a.out, "trainer"), report_to="none",
                       dataset_num_proc=1))
    trainer = train_on_responses_only(trainer, instruction_part="<|im_start|>user\n", response_part="<|im_start|>assistant\n")
    stats = trainer.train()
    print(stats)
    model.save_pretrained(os.path.join(a.out, "adapter"))
    tok.save_pretrained(os.path.join(a.out, "adapter"))
    json.dump({"base": os.path.abspath(a.base), "data": a.data, "examples": len(rows), "epochs": a.epochs, "lr": a.lr, "rank": a.rank,
               "loss": stats.training_loss}, open(os.path.join(a.out, "run.json"), "w"), indent=1)
    print("adapter saved in", os.path.join(a.out, "adapter"))


if __name__ == "__main__":
    main()
