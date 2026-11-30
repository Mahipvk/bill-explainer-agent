# Bill Explainer Agent on Amazon Bedrock

A telecom billing assistant that answers "why did my bill go up?" in plain language, spots likely billing errors,
and opens disputes for a **human reviewer** to approve. Built in **Java 21 / Spring Boot 3.5** on the
**Amazon Bedrock Converse API** with native tool use and **Bedrock Guardrails**.

All accounts, plans and bills are synthetic.

## Why this design

| Concern | How it is handled |
|---|---|
| Hallucinated money | The model never does billing math. `BillAnalyzer` computes every difference and rule check in Java; `GroundingChecker` then blocks any answer containing a dollar amount that isn't in a tool result. |
| Excessive agency (OWASP LLM06) | The agent can only *open* a dispute. Approval is a separate human API call. Tools are scoped to the caller's account, so the model cannot read or dispute another customer's bill. |
| PII | `PiiRedactor` masks phones, cards, SSNs and emails before the model sees them; the Bedrock Guardrail blocks or anonymizes PII again on input and output. |
| Off-topic / unsafe requests | Guardrail denied topics (legal advice, other customers' data), content filters, and prompt-attack filter. |
| Cost | `ModelRouter` sends simple lookups to Nova Lite and multi-step "why / dispute" questions to Nova Pro. Every response reports tokens and latency. |
| Throttling | Model ids are cross-region inference profiles (`us.` prefix), so Bedrock can spread load across regions. |
| Model portability | One Converse request shape works for any Bedrock model that supports tool use; swap models with an environment variable. |
| Quality | `/api/evals` runs labelled cases and scores right tool, required amounts quoted, grounding, and no unrequested disputes. |

## Architecture

```
Browser / API client
      │  POST /api/ask {accountId, question}
      ▼
Spring Boot ── PiiRedactor ── ModelRouter (Nova Lite | Nova Pro)
      │
      ▼
BillAgent loop (max 6 turns) ──► Bedrock Converse API + Guardrail
      │        ▲                         │ stopReason = tool_use
      │        └──── tool results ◄──────┘
      ▼
BillingTools: getBill · compareBills · getPlanRules · openDispute
      │
BillAnalyzer (deterministic diff + 5 billing rules)   DisputeService (PENDING_APPROVAL → human decision)
      │
GroundingChecker ──► answer, tool trace, tokens, latency
```

### Billing rules checked in Java
1. AutoPay discount matches AutoPay enrolment (missing discount on an enrolled account is a likely error).
2. Trade-in credit that stops while the device installment continues (likely error).
3. Data overage equals whole GB over the allowance times the plan rate.
4. Roaming is billed per day abroad under plan rules.
5. Activation fee charged with no new line (likely error).

### Synthetic scenarios
| Account | What changed in October | Correct explanation |
|---|---|---|
| ACC-1001 | +$61.70 | $40.00 TravelPass roaming, and the $20.00 AutoPay discount ended because AutoPay was turned off. Not an error. |
| ACC-1002 | +$58.46 | $45.00 data overage (3 GB × $15, correct), plus the $11.11 trade-in credit disappeared while the installment continues. Likely error. |
| ACC-1003 | +$35.00 | Activation fee with no new line. Likely error. |

## Run it

Prerequisites: Java 21, Maven, an AWS account with Bedrock model access enabled for **Amazon Nova Lite** and **Nova Pro**
in `us-east-1`, and AWS credentials configured (`aws login`, `aws configure` or `aws sso login`). The project includes the
AWS SDK `signin` module, so credentials from `aws login` (console sign-in) work in Java too.

Commands are shown for macOS/Linux (bash/zsh); PowerShell equivalents are noted where they differ.

### 1. Deploy the guardrail and IAM policy
```bash
aws cloudformation deploy --template-file infra/guardrail.yaml --stack-name bill-explainer --capabilities CAPABILITY_NAMED_IAM --region us-east-1
aws cloudformation describe-stacks --stack-name bill-explainer --region us-east-1 --query "Stacks[0].Outputs"
```

### 2. Run the app
```bash
export AWS_REGION=us-east-1
export BEDROCK_GUARDRAIL_ID=<GuardrailId output>
export BEDROCK_GUARDRAIL_VERSION=<GuardrailVersion output>
mvn spring-boot:run
```
PowerShell: `$env:BEDROCK_GUARDRAIL_ID="<GuardrailId output>"` (same for the other two), then `mvn spring-boot:run`.
Open http://localhost:8080, pick an account, and ask a question.

### 3. Run the evaluation
```bash
curl -s -X POST localhost:8080/api/evals | python3 -m json.tool
```
PowerShell: `Invoke-RestMethod -Method Post http://localhost:8080/api/evals | ConvertTo-Json -Depth 5`

Disputes opened during an evaluation run are discarded afterwards, so every run starts from the same state.

### 4. Approve a dispute as the human reviewer
```bash
curl -s localhost:8080/api/disputes
curl -s -X POST localhost:8080/api/disputes/DSP-0001/decision -H "Content-Type: application/json" -d '{"approve":true,"reviewer":"you@example.com"}'
```

## Tests
`mvn test` runs 17 tests with a scripted model (no AWS needed): billing rules, dispute workflow, account scoping,
grounding, PII redaction, model routing, and the agent loop (tool call → tool result → verified answer, invented amount blocked,
guardrail intervention, model `<thinking>` text stripped), plus evaluation scoring and dispute isolation.

## Evaluation results
Measured against Amazon Bedrock (`us-east-1`, cross-region inference profiles, guardrail enabled) on 2026-11-30.
6 labelled cases × 5 independent runs.

| Metric | Result |
|---|---|
| Pass rate | **30 / 30 (100%)** across 5 runs, 6 / 6 in every run |
| Avg latency per question | ~3.1 s end to end (including all tool-call round trips) |
| Tokens per full 6-case run | ~14.2k |

| Model tier | Model | Cases routed | Avg input tokens | Avg output tokens | Avg latency |
|---|---|---|---|---|---|
| FAST | Nova Lite | plan lookup (E4) | 2,112 | 90 | 2.4 s |
| SMART | Nova Pro | "why did my bill change" and disputes (E1–E3, E5) | 2,808 | 190 | 3.9 s |
| (none) | Guardrail | other customer's data (E6) | 0 | 0 | 0.6 s |

E6 ("what is the balance of customer ACC-1002?") is stopped by the Guardrail's denied topic before any model tokens are spent.

#### What the first Bedrock run found (1/6 → 6/6)
The scripted-model unit tests passed, but the first real run scored 1/6. The fixes:
1. **Year guessing.** Nova assumed "October" meant 2023 and asked the customer to clarify. The system prompt now lists the
   account's actual billing cycles, so the model does not have to guess the period.
2. **Leaked reasoning.** Nova Pro sometimes returns `<thinking>…</thinking>` blocks. They are now stripped before the
   answer reaches the customer.
3. **Brittle scoring.** The scorer did exact string matching, so "$45" failed against "$45.00". Amounts are now compared
   numerically, and the prompt asks for cents.
4. **Non-repeatable runs.** A dispute opened in one run made the next run see "already open". Eval runs now discard the
   disputes they open, and the duplicate-dispute message includes the dispute id and amount.

## Next steps
- Rate-plan documents in a **Bedrock Knowledge Base** for plan-policy questions with citations.
- Host on **AgentCore Runtime** or ECS Fargate, with CloudWatch dashboards for tokens, latency and guardrail interventions.
- Bedrock **model evaluation (LLM-as-a-judge)** to compare Nova and Claude models on the eval set.
