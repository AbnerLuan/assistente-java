package br.com.confirmia.assistente.base.equipe.cobranca;

import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.email.CotaDeEmail.Classe;
import br.com.confirmia.assistente.base.email.EnvioDeEmail;
import br.com.confirmia.assistente.base.email.ModelosDeEmail;
import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * Os avisos da cobrança (spec A, D16): à equipe, por e-mail ({@code assistente.conta.email-da-equipe}), um por transição ruim, falha de evento, estorno e contestação, e 3 dias antes do
 * fim de um teste sem cobrança; ao responsável da conta, o reajuste de preço (D15). Nunca falha para quem chama (sem carteiro, sem cota ou sem endereço, só o {@code WARN} e a tela). O texto
 * leva ids e estados, nunca nome, documento, e-mail, link de fatura ou corpo do Asaas. <b>Nenhuma mensagem de WhatsApp sobre cobrança sai daqui</b> (D16).
 */
@Component
@NoPerfilAtendimento
public class AvisosDaCobranca {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/uuuu");

	private final EnvioDeEmail envio;

	AvisosDaCobranca(EnvioDeEmail envio) {
		this.envio = envio;
	}

	/** Uma assinatura foi para {@code atrasada}, {@code suspensa} ou {@code cancelada}. */
	public void transicaoRuim(long assinaturaId, long clienteId, String de, String para, String origem, long idDoEvento) {
		if (!"atrasada".equals(para) && !"suspensa".equals(para) && !"cancelada".equals(para)) {
			return;
		}
		String texto = "Assinatura " + assinaturaId + " (cliente " + clienteId + "): " + de + " -> " + para + " (" + origem + ").";
		aEquipe("transicao:" + idDoEvento, "Deu Retorno: cobrança " + para + " (cliente " + clienteId + ")", "Cobrança: " + para, texto);
	}

	/** Um aviso livre à equipe (falha de evento, estorno, contestação, pagamento de assinatura cancelada), com a chave que o torna único. */
	public void aEquipe(String chave, String assunto, String titulo, String texto) {
		boolean saiu = envio.avisarAEquipe(para -> ModelosDeEmail.aviso(para, assunto, "cobranca:" + chave, titulo, texto));
		if (!saiu) {
			LOG.warn("Aviso da cobrança {} não saiu por e-mail: {}", chave, texto);
		}
	}

	/** O aviso de fim de teste sem cobrança nem cortesia. Falso se não saiu (o chamador tenta de novo na volta seguinte). */
	public boolean fimDoTeste(long assinaturaId, long clienteId, LocalDate fim) {
		return envio.avisarAEquipe(para -> ModelosDeEmail.aviso(para, "Deu Retorno: teste do cliente " + clienteId + " termina em " + fim.format(DATA),
				"cobranca:fim-do-teste:" + assinaturaId, "Fim de teste sem cobrança",
				"O teste da assinatura " + assinaturaId + " (cliente " + clienteId + ") termina em " + fim.format(DATA)
						+ " e não há cobrança nem cortesia. Ligue a cobrança ou dê a cortesia antes disso."));
	}

	/** O aviso de renovação do anual parcelado (spec AS, DAS.5): o período termina em {@code fim} e a renovação não é automática; a equipe liga de novo pelo mesmo botão. Falso se não saiu. */
	public boolean renovacao(long assinaturaId, long clienteId, LocalDate fim) {
		return envio.avisarAEquipe(para -> ModelosDeEmail.aviso(para,
				"Deu Retorno: renovar o anual do cliente " + clienteId + " (termina em " + fim.format(DATA) + ")",
				"cobranca:renovacao:" + assinaturaId + ":" + fim, "Renovação do anual em 12x",
				"O período do anual em parcelas da assinatura " + assinaturaId + " (cliente " + clienteId + ") termina em " + fim.format(DATA)
						+ ". A renovação não é automática: ligue o anual de novo na ficha de cobrança do cliente para criar o parcelamento do período seguinte."));
	}

	/** O aviso de reajuste ao responsável: o valor novo (já com as condições dele) e a data. Falso se não saiu. */
	public boolean reajuste(String para, long assinaturaId, long novoValorCentavos, LocalDate aPartirDe) {
		String valor = NumberFormat.getCurrencyInstance(Locale.of("pt", "BR")).format(novoValorCentavos / 100.0);
		try {
			envio.enviar(ModelosDeEmail.aviso(para, "Deu Retorno: novo valor da sua assinatura", "cobranca:reajuste:" + assinaturaId + ":" + aPartirDe,
					"Novo valor da assinatura", "O valor da sua assinatura passa a ser " + valor + " a partir do vencimento de " + aPartirDe.format(DATA)
							+ ". Se tiver dúvida, fale com a gente: " + ModelosDeEmail.empresa().email() + "."),
					Classe.OPERACAO);
			return true;
		}
		catch (ErroHttp semEnvio) {
			LOG.warn("O aviso de reajuste da assinatura {} não saiu", assinaturaId);
			return false;
		}
	}
}
