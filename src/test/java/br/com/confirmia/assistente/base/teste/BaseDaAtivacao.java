package br.com.confirmia.assistente.base.teste;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.test.web.servlet.MvcResult;

/**
 * Base dos testes do formulário de ativação e da fila de aprovação (spec C, C3): um cliente {@code pendente} nasce pelo cadastro por e-mail e a verificação (o caminho real), e os
 * atalhos preenchem, enviam, aprovam e recusam pela API. Cada cliente novo avança o relógio em 2 horas e usa um IP próprio: o limite de cadastros por IP e por hora (D16) não entra
 * no caminho dos testes que criam vários.
 */
public abstract class BaseDaAtivacao extends BaseDoCadastro {

	/** Um cliente pendente criado pelo cadastro, com a sessão do primeiro usuário. */
	protected record Pendente(long clienteId, long usuarioId, String email, String sessao) {
	}

	private int contador;

	/** O cadastro, o e-mail, a verificação e a sessão do responsável; o cliente nasce {@code pendente}. */
	protected Pendente novoPendente(String email) {
		contador++;
		relogio.avancar(Duration.ofHours(2));
		String ip = "203.0.113." + contador;
		assertThat(status(cadastrarDeIp(email, ip))).isEqualTo(202);
		var verificado = verificarDeIp(carteiro.tokenDoUltimo(), SENHA, ip);
		assertThat(status(verificado)).as(texto(verificado)).isEqualTo(200);
		long clienteId = escalarNaCamada(Long.class,
				"SELECT a.cliente_id FROM equipe.ativacao a WHERE a.criado_em = (SELECT max(criado_em) FROM equipe.ativacao)");
		long usuarioId = escalarNoCliente(clienteId, Long.class, "SELECT id FROM painel_usuario");
		return new Pendente(clienteId, usuarioId, email, corpo(verificado).get("token").asString());
	}

	/** As respostas de um formulário completo e válido (dados sintéticos). */
	protected static Map<String, Object> respostasCompletas(String clinica) {
		var respostas = new LinkedHashMap<String, Object>();
		respostas.put("nome_da_clinica", clinica);
		respostas.put("razao_social", clinica + " Estética Ltda");
		respostas.put("documento", "11.222.333/0001-81");
		respostas.put("cidade", "Cidade de Teste");
		respostas.put("nicho", "estetica");
		respostas.put("whatsapp", "(11) 91234-5678");
		respostas.put("horario_de_atendimento", "Seg a sex, 9h às 18h");
		respostas.put("conversas_por_dia", "10_a_30");
		respostas.put("servicos_e_precos", "Limpeza de pele: R$ 150");
		respostas.put("perguntas_frequentes", "Aceita cartão? Sim.");
		respostas.put("como_conheceu", "Indicação");
		return respostas;
	}

	/** Os quatro documentos do envio na versão vigente. */
	protected static List<Map<String, String>> aceitesDoEnvio() {
		return List.of(Map.of("documento", "contrato-de-servico", "versao", "1"), Map.of("documento", "tratamento-de-dados", "versao", "1"),
				Map.of("documento", "termo-do-teste", "versao", "1"), Map.of("documento", "termo-de-risco-da-conexao", "versao", "1"));
	}

	protected MvcResult salvarRascunho(Pendente p, Map<String, Object> respostas) {
		return enviar("PUT", "/api/conta/ativacao", p.sessao(), json("respostas", respostas));
	}

	protected MvcResult enviarFormulario(Pendente p, List<Map<String, String>> aceites) {
		return enviar("POST", "/api/conta/ativacao/enviar", p.sessao(), json("aceites", aceites));
	}

	/** Preenche tudo e envia, conferindo os dois {@code 200}. */
	protected void preencherEEnviar(Pendente p, String clinica) {
		var salvo = salvarRascunho(p, respostasCompletas(clinica));
		assertThat(status(salvo)).as(texto(salvo)).isEqualTo(200);
		var enviado = enviarFormulario(p, aceitesDoEnvio());
		assertThat(status(enviado)).as(texto(enviado)).isEqualTo(200);
	}

	protected MvcResult aprovar(long clienteId) {
		return enviar("POST", "/api/equipe/cadastros/" + clienteId + "/aprovar", tokenDaEquipe(), (String) null);
	}

	protected MvcResult recusar(long clienteId, String motivo) {
		return enviar("POST", "/api/equipe/cadastros/" + clienteId + "/recusar", tokenDaEquipe(), json("motivo", motivo));
	}
}
