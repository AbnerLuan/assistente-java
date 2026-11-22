package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * CA08.30 (garantia 3): a mesma pessoa em dois números não mistura fatos, limpeza, limite nem eco; a resposta sai pela
 * instância do número que recebeu. Nenhuma consulta nova filtra só por jid. Fonte: test_ca02_5_*, test_ca02_6_*,
 * test_isolamento_entre_numeros.
 */
@Timeout(90)
class IsolamentoDoEnvioTest extends BaseDoTratador {

	// port: test_ca02_5_mesma_pessoa_dois_numeros_anotar_nao_vaza
	@Test
	void ca08_30_anotar_em_um_numero_nao_aparece_no_memoria_do_outro() {
		long beta = numeroBeta();
		long a = autorizada(CLIENTE);
		long b = autorizadaEm(beta, CLIENTE);
		postar(inst("teste"), msg(CLIENTE).texto("ANOTAR segredo-do-numero-1"));
		esperarEnvios(1);
		postar(inst("beta"), msg(CLIENTE).texto("MEMORIA"));
		esperarEnvios(2);
		assertThat(fatos(a)).containsExactly("segredo-do-numero-1");
		assertThat(fatos(b)).isEmpty();
		assertThat(envios().get(1).text()).isEqualTo("Ainda não guardei nenhum fato.");
		assertThat(envios().get(1).text()).doesNotContain("segredo-do-numero-1");
	}

	// port: test_ca02_6_resposta_sai_pela_instancia_b
	@Test
	void ca08_30_a_resposta_sai_pela_instancia_do_numero_que_recebeu() {
		long beta = numeroBeta();
		autorizada(CLIENTE);
		autorizadaEm(beta, CLIENTE);
		postar(inst("beta"), msg(CLIENTE).texto("ANOTAR x"));
		esperarEnvios(1);
		assertThat(evo.chamadas("sendtext").getFirst().caminho()).isEqualTo("/message/sendText/" + inst("beta"));
		assertThat(envios().getFirst().instancia()).isEqualTo(inst("beta"));
		// o sendText já chegou à Evolution falsa, mas o mensagem_enviada só é gravado depois da resposta dela (ainda sob o lock)
		esperarAte(() -> !enviadasRegistradas(beta).isEmpty(), 15);
		assertThat(enviadasRegistradas(beta)).containsExactly("BOT1");
		assertThat(enviadasRegistradas(idPrincipal)).isEmpty();
	}

	// port: test_ca02_6_eco_real_do_envio_b
	@Test
	void ca08_30_o_eco_real_do_envio_de_b_e_reconhecido_so_em_b() {
		long beta = numeroBeta();
		autorizada(CLIENTE);
		autorizadaEm(beta, CLIENTE);
		postar(inst("beta"), msg(CLIENTE).texto("ANOTAR x"));
		esperarEnvios(1);
		postar(inst("beta"), msg(CLIENTE, "BOT1").deMim().texto("Anotado como fato 1."));
		esperarAte(() -> log.quantos("DEBUG", "Eco do envio BOT1 ignorado") == 1, 10);
		// o mesmo key.id chegando como fromMe ao número A não é eco dele (não está em mensagem_enviada de A)
		postar(inst("teste"), msg(CLIENTE, "BOT1").deMim().texto("Anotado como fato 1."));
		aquietar();
		assertThat(log.quantos("DEBUG", "Eco do envio BOT1 ignorado")).isEqualTo(1);
	}

	@Test
	void ca08_30_limpar_e_limite_sao_por_conversa_do_numero() {
		long beta = numeroBeta();
		long a = autorizada(CLIENTE);
		long b = autorizadaEm(beta, CLIENTE);
		jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (?, ?, 'user', 'x', '2026-10-01T00:00:00')")
			.params(a, CLIENTE).update();
		jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (?, ?, 'user', 'y', '2026-10-01T00:00:00')")
			.params(b, CLIENTE).update();
		jdbc.sql("UPDATE conversa SET limite_diario_usd = 0 WHERE id = ?").param(a).update();
		postar(inst("beta"), msg(CLIENTE).texto("LIMPAR"));
		esperarEnvios(1);
		assertThat(conversaDe(a).get("contexto_desde_id")).isEqualTo(0);
		assertThat(((Number) conversaDe(b).get("contexto_desde_id")).longValue()).isPositive();
		// o limite 0 do número A não bloqueia o B
		postar(inst("beta"), msg(CLIENTE).texto("oi"));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().contexto().numero().instancia()).isEqualTo(inst("beta"));
	}

	@Test
	void ca08_30_gasto_e_aviso_de_um_numero_nao_calam_o_outro() {
		long beta = numeroBeta();
		long a = autorizada(CLIENTE);
		long b = autorizadaEm(beta, CLIENTE);
		jdbc.sql("UPDATE conversa SET limite_diario_usd = 0.1 WHERE id IN (?, ?)").params(a, b).update();
		inserirUso(a, CLIENTE, 5.0, hoje() + "T09:00:00");
		assertThat(respostaA(msg(CLIENTE).texto("oi"))).startsWith("Limite diário");
		postar(inst("beta"), msg(CLIENTE).texto("oi do beta"));
		esperarCerebro(1);
		assertThat(conversaDe(b).get("limite_avisado_em")).isNull();
	}

	@Test
	void ca08_30_lembrete_de_um_numero_sai_pela_instancia_dele_e_nao_pela_do_outro() {
		long beta = numeroBeta();
		autorizada(CLIENTE);
		long cb = autorizadaEm(beta, CLIENTE);
		semearLembrete(cb, "do beta", agoraMais(-60));
		var lembretes = contextoDe(br.com.confirmia.assistente.agentes.DisparoDeLembretes.class);
		lembretes.verificarUmaVez();
		assertThat(envios()).hasSize(1);
		assertThat(envios().getFirst().instancia()).isEqualTo(inst("beta"));
	}

	@org.springframework.beans.factory.annotation.Autowired
	private org.springframework.context.ApplicationContext contexto;

	private <T> T contextoDe(Class<T> tipo) {
		return contexto.getBean(tipo);
	}

	// "Nenhuma consulta nova filtra só por jid": o código novo desta spec sempre junta numero_id ou conversa_id ao jid
	@Test
	void ca08_30_nenhuma_consulta_do_codigo_novo_filtra_so_por_jid() throws Exception {
		var achados = new ArrayList<String>();
		var padrao = Pattern.compile("\\bjid\\s*=\\s*\\?");
		for (String pacote : new String[] { "canal", "webhook", "agentes" }) {
			Path dir = Path.of("src/main/java/br/com/confirmia/assistente/" + pacote);
			if (!Files.isDirectory(dir)) {
				continue;
			}
			try (Stream<Path> arquivos = Files.walk(dir)) {
				for (Path arquivo : arquivos.filter(p -> p.toString().endsWith(".java")).toList()) {
					var linhas = Files.readAllLines(arquivo);
					for (int i = 0; i < linhas.size(); i++) {
						if (!padrao.matcher(linhas.get(i)).find()) {
							continue;
						}
						String janela = String.join(" ", linhas.subList(Math.max(0, i - 4), Math.min(linhas.size(), i + 3)));
						boolean ok = janela.contains("numero_id") || janela.contains("conversa_id") || janela.contains("FROM admin");
						if (!ok) {
							achados.add(arquivo.getFileName() + ":" + (i + 1) + " " + linhas.get(i).strip());
						}
					}
				}
			}
		}
		assertThat(achados).as("consultas que filtram só por jid").isEmpty();
	}

	@Test
	void ca08_30_o_codigo_novo_existe_para_a_varredura_nao_ser_vazia() throws Exception {
		// guarda contra a vacuidade do teste acima: o pacote canal/ da spec 08 precisa existir na produção
		assertThat(Files.isDirectory(Path.of("src/main/java/br/com/confirmia/assistente/canal"))).isTrue();
		try (Stream<Path> arquivos = Files.walk(Path.of("src/main/java/br/com/confirmia/assistente/canal"))) {
			assertThat(arquivos.filter(p -> p.toString().endsWith(".java")).count()).isGreaterThanOrEqualTo(4);
		}
	}
}
