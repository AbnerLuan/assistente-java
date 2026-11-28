package br.com.confirmia.assistente.suporte.alertas;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.email.CotaDeEmail.Classe;
import br.com.confirmia.assistente.base.email.Email;
import br.com.confirmia.assistente.base.email.EnvioDeEmail;
import br.com.confirmia.assistente.base.equipe.suporte.AlertasRegistrados;
import br.com.confirmia.assistente.base.equipe.suporte.ResumoDoCliente;
import br.com.confirmia.assistente.base.equipe.suporte.ResumosDosClientes;
import br.com.confirmia.assistente.base.equipe.suporte.ResumosDosClientes.ClienteNaLista;
import br.com.confirmia.assistente.suporte.ListaDeClientes;

/**
 * Os alertas à equipe por e-mail (spec Suporte, S4, D11): ao fim de cada volta da fotografia, para cada condição nova de cada cliente (número desconectado há mais de 30
 * minutos, limite de custo a 80% e a 100%, fotografia com erro), manda <b>um</b> e-mail para {@code assistente.conta.email-da-equipe} pelo {@link EnvioDeEmail} e grava a linha em
 * {@code equipe.alerta_da_equipe}. Idempotente pela linha (cliente, tipo, dia) mais a {@code Idempotency-Key} {@code alerta:<cliente>:<tipo>:<dia>}. O e-mail leva só o nome do
 * cliente, o tipo e o link da ficha: nunca telefone, conversa nem valor em dólar. Nunca WhatsApp. Só com {@code assistente.suporte.alertas.ativo}. Os limites de custo avisam uma vez
 * por mês (o dia gravado é o primeiro do mês): um cliente acima de 80% o mês inteiro não vira um e-mail por dia.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = {"assistente.suporte.ativo", "assistente.suporte.alertas.ativo"}, havingValue = "true")
public class AlertasDaEquipe {

	private static final Logger LOG = LoggerFactory.getLogger(AlertasDaEquipe.class);
	private static final String TAREFA = "alertas da equipe";
	private static final Map<String, String> TIPOS_PELOS_SELOS = Map.of("numero_desconectado", "numero_desconectado", "custo_80", "limite_80", "custo_100",
			"limite_100",
			"fotografia_falhou", "fotografia_falhou");
	private static final Map<String, String> TEXTO_DO_TIPO = Map.of(
			"numero_desconectado", "um número está desconectado há mais de 30 minutos",
			"limite_80", "o uso de IA do mês passou de 80% do limite",
			"limite_100", "o uso de IA do mês chegou ao limite",
			"fotografia_falhou", "a fotografia do cliente falhou");

	private final ResumosDosClientes resumos;
	private final ListaDeClientes lista;
	private final AlertasRegistrados registrados;
	private final EnvioDeEmail envio;
	private final Clock relogio;
	private final String emailDaEquipe;
	private final String enderecoPublico;

	AlertasDaEquipe(ResumosDosClientes resumos, ListaDeClientes lista, AlertasRegistrados registrados, EnvioDeEmail envio, Clock relogio,
			@Value("${assistente.conta.email-da-equipe:}") String emailDaEquipe,
			@Value("${assistente.conta.endereco-publico:https://app.deuretorno.com.br}") String enderecoPublico) {
		this.resumos = resumos;
		this.lista = lista;
		this.registrados = registrados;
		this.envio = envio;
		this.relogio = relogio;
		this.emailDaEquipe = emailDaEquipe.strip();
		this.enderecoPublico = enderecoPublico.strip().replaceAll("/+$", "");
	}

	/**
	 * Avalia a fotografia que acabou de ser gravada e avisa o que é novo. Uma falha (o carteiro desligado, a cota, o provedor) deixa a linha sem gravar e a próxima volta tenta
	 * de novo; nunca impede o resto da volta nem derruba a tarefa. Sem destinatário configurado, não faz nada.
	 */
	public void avaliar() {
		if (emailDaEquipe.isEmpty()) {
			return;
		}
		int enviados = 0;
		int falhas = 0;
		for (ClienteNaLista cliente : resumos.listar(null)) {
			ResumoDoCliente resumo = cliente.resumo();
			if (resumo == null) {
				continue;
			}
			for (String selo : lista.atencao(resumo)) {
				String tipo = TIPOS_PELOS_SELOS.get(selo);
				if (tipo == null) {
					continue;
				}
				try {
					if (avisar(cliente, tipo)) {
						enviados++;
					}
				}
				catch (RuntimeException falha) {
					falhas++;
					// Sem a mensagem: o 503 do envio e o detalhe do carteiro não têm o que logar além do tipo e do cliente
					LOG.warn("Tarefa {}: o alerta {} do cliente {} não saiu (a próxima volta tenta de novo)", TAREFA, tipo, cliente.id());
				}
			}
		}
		LOG.info("Tarefa {}: {} alerta(s) enviado(s), {} que não saiu(ram)", TAREFA, enviados, falhas);
	}

	private boolean avisar(ClienteNaLista cliente, String tipo) {
		LocalDate dia = diaDoAlerta(tipo);
		if (registrados.jaAvisado(cliente.id(), tipo, dia)) {
			return false;
		}
		envio.enviar(email(cliente, tipo, dia), Classe.OPERACAO);
		registrados.registrar(cliente.id(), tipo, dia);
		return true;
	}

	private LocalDate diaDoAlerta(String tipo) {
		LocalDate hoje = LocalDate.now(relogio);
		return tipo.startsWith("limite_") ? hoje.withDayOfMonth(1) : hoje;
	}

	private Email email(ClienteNaLista cliente, String tipo, LocalDate dia) {
		String link = enderecoPublico + "/admin/equipe/clientes/" + cliente.id();
		String assunto = "Deu Retorno: " + cliente.nome() + " precisa de atenção";
		String texto = "Cliente " + cliente.nome() + ": " + TEXTO_DO_TIPO.get(tipo) + ".";
		return montar(assunto, texto, link, "alerta:" + cliente.id() + ":" + tipo + ":" + dia);
	}

	private Email montar(String assunto, String texto, String link, String chave) {
		String html = "<div style=\"font-family:Inter,Arial,sans-serif;max-width:520px;margin:0 auto;padding:24px;color:#1f2937\"><p>" + escapar(texto)
				+ "</p><p><a href=\"" + escapar(link)
				+ "\">Abrir a ficha do cliente</a></p><p style=\"font-size:12px;color:#6b7280\">Aviso automático.</p></div>";
		return new Email(emailDaEquipe, assunto, html, texto + "\n\nFicha do cliente: " + link + "\n\nAviso automático.\n", chave);
	}

	private static String escapar(String texto) {
		return texto.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
	}
}
