package br.com.confirmia.assistente.base.equipe.cobranca;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O que o cliente vê da própria cobrança (spec A, D19): qualquer usuário recebe o que a faixa do painel precisa; só o responsável recebe também o plano, o valor, o próximo
 * vencimento, o link da fatura e o histórico. Lê pela função {@code equipe.fatos_da_cobranca} com o contexto do próprio cliente (o banco só devolve a cobrança dele). Nenhum motivo
 * interno (cortesia, baixa manual, suspensão), tipo de condição ou id do Asaas sai daqui.
 */
@Component
@NoPerfilAtendimento
public class CobrancaDoCliente {

	private final RepositorioDaCobranca repositorio;
	private final ConfigDaCobranca config;
	private final Clock relogio;
	private final ObjectProvider<DoAsaas> doAsaas;

	CobrancaDoCliente(RepositorioDaCobranca repositorio, ConfigDaCobranca config, Clock relogio, ObjectProvider<DoAsaas> doAsaas) {
		this.doAsaas = doAsaas;
		this.repositorio = repositorio;
		this.config = config;
		this.relogio = relogio;
	}

	/** {@code {"estado": null}} se o cliente não tem assinatura. Roda no contexto do cliente. */
	public Map<String, Object> ler(long clienteId, boolean responsavel) {
		var saida = new LinkedHashMap<String, Object>();
		FatosDaCobranca f = repositorio.fatos(clienteId);
		if (f == null) {
			saida.put("estado", null);
			return saida;
		}
		LocalDate hoje = LocalDate.now(relogio);
		var a = f.assinatura();
		var entrada = f.entrada(hoje);
		var resultado = EstadoDaAssinatura.calcular(entrada, hoje, config.regras());
		// Spec X, lote 6 (X20): a conta que a equipe marcou como teste não tem fim de teste, atraso nem suspensão; o cliente nunca sabe da marca, só não vê o relógio
		boolean deTeste = a.contaDeTeste();
		saida.put("estado", deTeste ? resultado.estado().valor() : a.estado());
		LocalDate fimDoTeste = deTeste ? null : f.fimDoTeste(hoje);
		saida.put("teste_ate", fimDoTeste == null ? null : fimDoTeste.toString());
		boolean atrasada = !deTeste && ("atrasada".equals(a.estado()) || ("suspensa".equals(a.estado()) && !"equipe".equals(a.suspensaPor())));
		saida.put("dias_de_atraso", atrasada ? resultado.diasDeAtraso() : 0);
		LocalDate maisAntigo = EstadoDaAssinatura.vencimentoEmAbertoMaisAntigo(entrada, hoje);
		saida.put("suspensao_em",
				!deTeste && "atrasada".equals(a.estado()) && maisAntigo != null ? maisAntigo.plusDays(config.regras().diasParaSuspender()).toString() : null);
		saida.put("cortesia", f.cortesiaVigente(hoje));
		if (!responsavel) {
			return saida;
		}
		// Spec X, lote 2 (DXL2.6): a cobrança está ligada no Asaas? Sem isso a data do primeiro vencimento é só um cálculo, não uma cobrança marcada (o id nunca sai)
		saida.put("cobranca_ativa", a.asaasAssinaturaId() != null || a.parcelamentoId() != null);
		saida.put("plano", a.planoNome());
		// Spec AS: a periodicidade, o anual em parcelas no cartão (12x de R$ 237,00) e o botão "Cadastrar cartão" (só o mensal ainda não ligado, com o Asaas ligado)
		saida.put("periodicidade", a.periodicidade());
		saida.put("parcelas", f.parcelado() ? a.anualParcelas() : null);
		saida.put("parcela_centavos", f.parcelado() ? a.anualParcelaCentavos() : null);
		saida.put("cartao_confirmado", a.cartaoConfirmadoEm() != null);
		saida.put("pode_cadastrar_cartao", doAsaas.getIfAvailable() != null && "mensal".equals(a.periodicidade()) && a.asaasAssinaturaId() == null
				&& !"cancelada".equals(a.estado()));
		LocalDate proximo = f.proximoVencimento(hoje);
		saida.put("valor_centavos", f.valorDoVencimento(proximo));
		saida.put("proximo_vencimento", proximo.toString());
		saida.put("reajuste_em", a.reajusteEm() == null ? null : a.reajusteEm().toString());
		saida.put("reajuste_valor_centavos", a.reajusteEm() == null ? null : f.valorDoVencimento(a.reajusteEm()));
		LocalDate condicaoAte = null;
		for (var c : f.condicoes()) {
			boolean comercial = ValorDaAssinatura.PRECO_ESPECIAL.equals(c.tipo()) || ValorDaAssinatura.DESCONTO_PERCENTUAL.equals(c.tipo())
					|| ValorDaAssinatura.DESCONTO_VALOR.equals(c.tipo());
			if (comercial && c.valeEm(hoje) && c.fim() != null && (condicaoAte == null || c.fim().isBefore(condicaoAte))) {
				condicaoAte = c.fim();
			}
		}
		saida.put("condicao_ate", condicaoAte == null ? null : condicaoAte.toString());
		String link = null;
		LocalDate maisVelho = null;
		var historico = new ArrayList<Map<String, Object>>();
		for (var p : f.pagamentos()) {
			if ("cancelado".equals(p.estado())) {
				continue;
			}
			if (("pendente".equals(p.estado()) || "atrasado".equals(p.estado())) && p.linkFatura() != null
					&& (maisVelho == null || p.vencimento().isBefore(maisVelho))) {
				maisVelho = p.vencimento();
				link = p.linkFatura();
			}
			var linha = new LinkedHashMap<String, Object>();
			linha.put("vencimento", p.vencimento().toString());
			linha.put("valor_centavos", p.valorCentavos());
			// A baixa manual e a cobrança sem forma escolhida não revelam o motivo interno
			linha.put("forma", "manual".equals(p.forma()) || "indefinida".equals(p.forma()) ? "outra" : p.forma());
			linha.put("estado", "contestado".equals(p.estado()) || "estornado".equals(p.estado()) ? "em_analise" : p.estado());
			linha.put("pago_em", p.pagoEm() == null ? null : p.pagoEm().toString());
			linha.put("link_fatura", p.linkFatura());
			historico.add(linha);
		}
		saida.put("link_pagamento", link);
		saida.put("historico", historico);
		return saida;
	}
}
