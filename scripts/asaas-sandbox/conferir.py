"""Lote 1 da spec AS: confere o Asaas de verdade, só contra o SANDBOX.

Uso:
    python scripts/asaas-sandbox/conferir.py <passo> [...]
    passos: ua, cliente, assinatura, pagar, checkout, parcelado, valor, cancelar, eventos, tudo

A chave vem de ASAAS_SANDBOX_KEY ou do arquivo apontado por ASAAS_SANDBOX_KEY_FILE
(padrão: ~/.asaas/sandbox.key). Nunca é impressa nem gravada. O script recusa rodar se a chave
não for de sandbox ($aact_hmlg_) ou se a URL não for a do sandbox.

As respostas (só o corpo, sem cabeçalhos) vão para scripts/asaas-sandbox/saida/ (fora do git).
Nenhum teste da suíte chama este script nem o sandbox.
"""

from __future__ import annotations

from typing import Any

import datetime as dt
import json
import os
import pathlib
import sys
import urllib.error
import urllib.request

URL = "https://api-sandbox.asaas.com/v3"
PREFIXO_SANDBOX = "$aact_hmlg_"
USER_AGENT = "DeuRetorno/1"
AQUI = pathlib.Path(__file__).resolve().parent
SAIDA = AQUI / "saida"
ESTADO = SAIDA / "estado.json"

# Cartões de teste publicados pelo Asaas para o sandbox (nunca valem fora dele).
CARTAO_APROVA = "4539656048392220"
CARTAO_RECUSA = "4916561358240741"
# CNPJ de teste com dígitos verificadores válidos (fictício).
CNPJ_TESTE = "39801703000154"
CNPJ_TESTE_2 = "11444777000161"
EMAIL_TESTE = os.environ.get("ASAAS_SANDBOX_EMAIL", "cliente-teste@example.com")


def chave() -> str:
    valor = os.environ.get("ASAAS_SANDBOX_KEY")
    if not valor:
        arquivo = pathlib.Path(os.environ.get("ASAAS_SANDBOX_KEY_FILE", pathlib.Path.home() / ".asaas" / "sandbox.key"))
        if not arquivo.exists():
            sys.exit("sem chave: defina ASAAS_SANDBOX_KEY ou ASAAS_SANDBOX_KEY_FILE")
        valor = arquivo.read_text(encoding="utf-8").strip()
    if not valor.startswith(PREFIXO_SANDBOX):
        sys.exit("recusado: a chave não é de sandbox")
    if "sandbox" not in URL:
        sys.exit("recusado: URL fora do sandbox")
    return valor


def hoje() -> dt.date:
    return dt.date.today()


def pedido(metodo: str, caminho: str, corpo: dict | None = None, *, user_agent: bool = True) -> tuple[int, Any]:
    cabecalhos = {"access_token": chave(), "Content-Type": "application/json", "Accept": "application/json"}
    if user_agent:
        cabecalhos["User-Agent"] = USER_AGENT
    dados = json.dumps(corpo).encode() if corpo is not None else None
    req = urllib.request.Request(URL + caminho, data=dados, method=metodo, headers=cabecalhos)
    if not user_agent:
        # urllib põe "Python-urllib/x" sozinho; para testar "sem User-Agent" mandamos vazio.
        req.add_header("User-Agent", "")
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            status, texto = resp.status, resp.read().decode("utf-8")
    except urllib.error.HTTPError as erro:
        status, texto = erro.code, erro.read().decode("utf-8", "replace")
    try:
        return status, json.loads(texto) if texto else None
    except json.JSONDecodeError:
        return status, texto


def gravar(nome: str, metodo: str, caminho: str, status: int, resposta: Any) -> None:
    SAIDA.mkdir(exist_ok=True)
    registro = {"pedido": f"{metodo} {caminho}", "status": status, "resposta": resposta}
    (SAIDA / f"{nome}.json").write_text(json.dumps(registro, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"[{status}] {nome}: {metodo} {caminho}")


def chamar(nome: str, metodo: str, caminho: str, corpo: dict | None = None, **kw) -> tuple[int, Any]:
    status, resposta = pedido(metodo, caminho, corpo, **kw)
    gravar(nome, metodo, caminho, status, resposta)
    return status, resposta


def estado() -> dict:
    return json.loads(ESTADO.read_text(encoding="utf-8")) if ESTADO.exists() else {}


def guardar(**valores) -> None:
    atual = estado()
    atual.update(valores)
    SAIDA.mkdir(exist_ok=True)
    ESTADO.write_text(json.dumps(atual, indent=2), encoding="utf-8")


def titular() -> dict:
    return {
        "name": "Titular Teste",
        "email": EMAIL_TESTE,
        "cpfCnpj": CNPJ_TESTE,
        "postalCode": "80010000",
        "addressNumber": "100",
        "phone": "4130000000",
        "mobilePhone": "41999990000",
    }


def cartao(numero: str) -> dict:
    validade = hoje().replace(year=hoje().year + 3)
    return {"holderName": "TITULAR TESTE", "number": numero, "expiryMonth": f"{validade.month:02d}",
            "expiryYear": str(validade.year), "ccv": "123"}


# 1. Prefixo e User-Agent
def passo_ua() -> None:
    print(f"prefixo da chave: {chave()[:len(PREFIXO_SANDBOX)]}")
    chamar("01-com-user-agent", "GET", "/customers?limit=1")
    chamar("01-sem-user-agent", "GET", "/customers?limit=1", user_agent=False)


# 2. Cliente: criar com CNPJ e (depois de ter cobrança) trocar cpfCnpj e name
def passo_cliente() -> None:
    ref = f"as-lote1-cliente-{hoje():%Y%m%d}"
    status, existente = chamar("02-busca-por-ref", "GET", f"/customers?externalReference={ref}")
    if status == 200 and existente.get("data"):
        cid = existente["data"][0]["id"]
    else:
        corpo = {**titular(), "name": "Clínica Teste Lote 1", "externalReference": ref, "notificationDisabled": True}
        _, criado = chamar("02-criar-cliente", "POST", "/customers", corpo)
        cid = criado["id"]
    guardar(cliente=cid, cliente_ref=ref)
    chamar("02-notificacoes-do-cliente", "GET", f"/customers/{cid}/notifications")


def passo_cliente_troca() -> None:
    cid = estado()["cliente"]
    chamar("02-trocar-documento-e-nome", "POST", f"/customers/{cid}",
           {"cpfCnpj": CNPJ_TESTE_2, "name": "Clínica Teste Lote 1 Renomeada"})
    chamar("02-cliente-depois-da-troca", "GET", f"/customers/{cid}")


# 3. Assinatura mensal no cartão com 1º vencimento em +30 dias
def passo_assinatura() -> None:
    est = estado()
    ref = f"as-lote1-assinatura-{hoje():%Y%m%d}"
    corpo = {"customer": est["cliente"], "billingType": "CREDIT_CARD", "cycle": "MONTHLY", "value": 297,
             "nextDueDate": str(hoje() + dt.timedelta(days=30)), "description": "Teste Lote 1",
             "externalReference": ref}
    status, assinatura = chamar("03-criar-assinatura", "POST", "/subscriptions", corpo)
    if status == 200:
        guardar(assinatura=assinatura["id"])
        _, cobrancas = chamar("03-cobrancas-da-assinatura", "GET", f"/payments?subscription={assinatura['id']}")
        if cobrancas.get("data"):
            guardar(cobranca_assinatura=cobrancas["data"][0]["id"])


# 4. Pagar com cartão que recusa e com o que aprova
def passo_pagar() -> None:
    est = estado()
    # Cobrança avulsa vencendo hoje, para ver os status sem esperar 30 dias.
    for nome, numero in (("recusa", CARTAO_RECUSA), ("aprova", CARTAO_APROVA)):
        _, cobranca = chamar(f"04-cobranca-{nome}", "POST", "/payments",
                             {"customer": est["cliente"], "billingType": "CREDIT_CARD", "value": 10,
                              "dueDate": str(hoje()), "description": f"Teste cartão {nome}",
                              "externalReference": f"as-lote1-pagar-{nome}"})
        pid = cobranca["id"]
        chamar(f"04-pagar-{nome}", "POST", f"/payments/{pid}/payWithCreditCard",
               {"creditCard": cartao(numero), "creditCardHolderInfo": titular()})
        chamar(f"04-depois-{nome}", "GET", f"/payments/{pid}")
        guardar(**{f"cobranca_{nome}": pid})
    if est.get("cobranca_assinatura"):
        pid = est["cobranca_assinatura"]
        chamar("04-pagar-1a-da-assinatura", "POST", f"/payments/{pid}/payWithCreditCard",
               {"creditCard": cartao(CARTAO_APROVA), "creditCardHolderInfo": titular()})
        chamar("04-1a-da-assinatura-depois", "GET", f"/payments/{pid}")
        chamar("04-assinatura-depois", "GET", f"/subscriptions/{est['assinatura']}")


# 5. Checkout recorrente (A4): o pagamento é feito à mão na página do Asaas
def passo_checkout() -> None:
    est = estado()
    corpo = {
        "billingTypes": ["CREDIT_CARD"],
        "chargeTypes": ["RECURRENT"],
        "minutesToExpire": 60,
        "externalReference": f"as-lote1-checkout-{hoje():%Y%m%d}",
        "callback": {"successUrl": "https://app.deuretorno.com.br/", "cancelUrl": "https://app.deuretorno.com.br/",
                     "expiredUrl": "https://app.deuretorno.com.br/"},
        "items": [{"name": "Plano mensal (teste)", "description": "Teste Lote 1", "quantity": 1, "value": 297}],
        "subscription": {"cycle": "MONTHLY", "nextDueDate": str(hoje() + dt.timedelta(days=30))},
        "customerData": {**titular(), "name": "Clínica Checkout Lote 1", "cpfCnpj": CNPJ_TESTE_2,
                         "address": "Rua José Loureiro", "province": "Centro"},
    }
    status, checkout = chamar("05-criar-checkout", "POST", "/checkouts", corpo)
    if status == 200:
        guardar(checkout=checkout.get("id"), checkout_link=checkout.get("link"))
        print("link do checkout:", checkout.get("link"))


def passo_checkout_depois() -> None:
    est = estado()
    ref = f"as-lote1-checkout-{hoje():%Y%m%d}"
    chamar("05-assinaturas-por-ref", "GET", f"/subscriptions?externalReference={ref}")
    chamar("05-cobrancas-por-ref", "GET", f"/payments?externalReference={ref}")
    chamar("05-clientes-por-doc", "GET", f"/customers?cpfCnpj={CNPJ_TESTE_2}")
    if est.get("checkout"):
        chamar("05-checkout", "GET", f"/checkouts/{est['checkout']}")


# 6. Anual 12x no cartão: cobrança parcelada
def passo_parcelado() -> None:
    est = estado()
    _, cobranca = chamar("06-criar-parcelado", "POST", "/payments",
                         {"customer": est["cliente"], "billingType": "CREDIT_CARD", "installmentCount": 12,
                          "totalValue": 2844, "dueDate": str(hoje() + dt.timedelta(days=30)),
                          "description": "Anual 12x (teste)", "externalReference": "as-lote1-anual-12x"})
    if isinstance(cobranca, dict) and cobranca.get("installment"):
        parcelamento = cobranca["installment"]
        guardar(parcelamento=parcelamento, parcela_1=cobranca["id"])
        chamar("06-parcelas", "GET", f"/payments?installment={parcelamento}")
        chamar("06-parcelamento", "GET", f"/installments/{parcelamento}")


def passo_parcelado_pagar() -> None:
    est = estado()
    chamar("06-pagar-parcelado", "POST", f"/payments/{est['parcela_1']}/payWithCreditCard",
           {"creditCard": cartao(CARTAO_APROVA), "creditCardHolderInfo": titular()})
    chamar("06-parcelas-depois", "GET", f"/payments?installment={est['parcelamento']}")


# 7. Mudar valor da assinatura (com pendentes) e cancelar
def passo_valor() -> None:
    est = estado()
    chamar("07-mudar-valor", "POST", f"/subscriptions/{est['assinatura']}",
           {"value": 267.3, "updatePendingPayments": True})
    chamar("07-cobrancas-depois-do-valor", "GET", f"/payments?subscription={est['assinatura']}")


def passo_cancelar() -> None:
    est = estado()
    chamar("07-cancelar-assinatura", "DELETE", f"/subscriptions/{est['assinatura']}")
    chamar("07-assinatura-cancelada", "GET", f"/subscriptions/{est['assinatura']}")
    chamar("07-cobrancas-depois-de-cancelar", "GET", f"/payments?subscription={est['assinatura']}")


# 8. Webhooks configurados e eventos (os corpos chegam no receptor local do Lote 2)
def passo_eventos() -> None:
    chamar("08-webhooks", "GET", "/webhooks")


PASSOS = {
    "ua": passo_ua,
    "cliente": passo_cliente,
    "assinatura": passo_assinatura,
    "pagar": passo_pagar,
    "cliente-troca": passo_cliente_troca,
    "checkout": passo_checkout,
    "checkout-depois": passo_checkout_depois,
    "parcelado": passo_parcelado,
    "parcelado-pagar": passo_parcelado_pagar,
    "valor": passo_valor,
    "cancelar": passo_cancelar,
    "eventos": passo_eventos,
}


def main(argumentos: list[str]) -> None:
    if not argumentos:
        sys.exit(__doc__)
    nomes = list(PASSOS) if argumentos == ["tudo"] else argumentos
    for nome in nomes:
        if nome not in PASSOS:
            sys.exit(f"passo desconhecido: {nome}")
        PASSOS[nome]()


if __name__ == "__main__":
    main(sys.argv[1:])
