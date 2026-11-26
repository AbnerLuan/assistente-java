package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da F3b, CAF3.19 e CAF3.22: a resposta ao cliente que escreveu nunca é bloqueada pelo limite de mensagens por hora nem pelo de envio em massa (só o
 * proativo espera), e o fonte só consulta o limite proativo nos dois lugares previstos.
 */
@Timeout(120)
class LimitesDasRespostasQaTest extends BaseDaNuvem {

	private long avisos() {
		return jdbc.sql("SELECT count(*) FROM aviso_de_limite").query(Long.class).single();
	}

	@Test
	void caf3_19_qa_a_resposta_do_agendador_sai_mesmo_com_o_teto_de_mensagens_por_hora_e_de_envio_em_massa_zerados() {
		PonteDasFalsas.nuvemPadrao(Nuvem.responder("Olá, tudo bem?"));
		PostgresDeTeste.comoDono("UPDATE limite_do_cliente SET mensagens_por_hora = 0, envio_em_massa_por_dia = 0");
		clienteEm("atend-a", numA, CLI, "primeira");
		config(numA, "modo", "ia_primeiro");
		cicloCom("oi", "Maria");
		assertThat(PonteDasFalsas.nuvemPedidos()).as("a IA foi chamada").hasSize(1);
		assertThat(enviadasAo(CLI)).as("a resposta saiu").contains("Olá, tudo bem?");
		assertThat(avisos()).as("a resposta não gera aviso de mensagens por hora (desvio PENDENTE: só o proativo avisa)").isZero();
	}

	@Test
	void caf3_19_qa_varias_respostas_seguidas_acima_do_teto_de_mensagens_por_hora_todas_saem() {
		PonteDasFalsas.nuvemPadrao(Nuvem.responder("Olá, tudo bem?"));
		PostgresDeTeste.comoDono("UPDATE limite_do_cliente SET mensagens_por_hora = 1");
		clienteEm("atend-a", numA, CLI, "primeira");
		config(numA, "modo", "ia_primeiro");
		cicloCom("oi", "Maria");
		cicloCom("e aí?", "Maria");
		cicloCom("ainda aí?", "Maria");
		assertThat(enviadasAo(CLI)).as("três respostas, teto de uma por hora").hasSize(3);
	}

	@Test
	void caf3_19_qa_so_o_envio_em_massa_e_o_lembrete_consultam_o_teto_de_mensagens_por_hora() throws IOException {
		var chamadores = new java.util.TreeSet<String>();
		try (Stream<Path> arquivos = Files.walk(Path.of("src/main/java"))) {
			for (Path arquivo : arquivos.filter(a -> a.toString().endsWith(".java")).toList()) {
				String nome = arquivo.getFileName().toString();
				if (nome.equals("PortaoDosLimites.java")) {
					continue;
				}
				String fonte = Files.readString(arquivo);
				if (fonte.contains("proativoBloqueado") || fonte.contains("proativoLiberadoEm") || fonte.contains("mensagensNaUltimaHora")
						|| fonte.contains("vagaDeMensagemEm")) {
					chamadores.add(nome);
				}
			}
		}
		// ConsumoDoCliente é o dono dos dois métodos de consumo; a retomada (VR, D5) é proativa e entra nessa conta
		assertThat(chamadores).isSubsetOf(List.of("DisparoDeLembretes.java", "EnvioEmMassa.java", "ConsumoDoCliente.java", "LacoDaRetomada.java"));
	}
}
