package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA08.16 (D10, roteamento.py:63-102): o CanalDaMensagem confere a origem da mensagem imediatamente antes de cada envio. Se,
 * enquanto a resposta é gerada, o key.id passa a constar em mensagem_enviada de outro número, ou o autor passa a ser
 * telefone/LID de um número, a resposta é descartada (INFO) e o envio devolve Envio(false); falha na conferência também
 * descarta. Os cenários de ping-pong entre dois números terminam com uma resposta por número.
 * Fonte: test_ca02_14_* de test_spec02_canal.py.
 */
@Timeout(120)
class OrigemConferidaTest extends BaseDoTratador {

	private static final String LID_ANONIMO = "933333333333333@lid";
	private final AtomicReference<Envio> resultado = new AtomicReference<>();
	private final java.util.List<Thread> entregas = new java.util.concurrent.CopyOnWriteArrayList<>();

	/** Entregas atrasadas do espelho precisam acabar antes do teste seguinte recriar o banco (senão postam num número que não existe mais). */
	@org.junit.jupiter.api.AfterEach
	void esperarEntregasAtrasadas() throws InterruptedException {
		for (Thread t : entregas) {
			t.join(15_000);
		}
		entregas.clear();
	}

	private void cerebroQue(Runnable antes, String resposta) {
		cerebro.aoReceber(c -> {
			antes.run();
			resultado.set(c.contexto().canal().enviarTexto(c.entrada().jid(), resposta, c.contexto().conversa().id()));
		});
	}

	private String descartada(String id) {
		return "Resposta à mensagem " + id + " descartada: ela é de outro número do bot (instância " + principal() + ")";
	}

	@Test
	void ca08_16_controle_nada_mudou_a_resposta_sai() {
		autorizada(CLIENTE);
		cerebroQue(() -> {
		}, "resposta normal");
		postar(msg(CLIENTE).texto("oi"));
		esperarEnvios(1);
		assertThat(envios().getFirst().text()).isEqualTo("resposta normal");
		esperarAte(() -> resultado.get() != null, 10);
		assertThat(resultado.get().ok()).isTrue();
		assertThat(log.tem("INFO", "descartada")).isFalse();
	}

	// port: test_ca02_14_v2_barreira_sob_o_lock_pega_envio_registrado_durante_a_espera
	@Test
	void ca08_16_key_id_que_passa_a_constar_em_mensagem_enviada_de_outro_numero_descarta_a_resposta() {
		long beta = numeroBeta();
		autorizada(CLIENTE);
		cerebroQue(() -> jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) "
				+ "VALUES (?, 'WA-CORRIDA', NULL, '2026-10-01T00:00:00')").param(beta).update(), "não pode sair");
		postar(msg(CLIENTE, "WA-CORRIDA").texto("oi"));
		esperarCerebro(1);
		aquietar();
		assertThat(resultado.get()).isEqualTo(new Envio(false, null));
		assertThat(envios()).isEmpty();
		assertThat(log.tem("INFO", descartada("WA-CORRIDA"))).as(log.tudo()).isTrue();
		assertThat(enviadasRegistradas(idPrincipal)).isEmpty();
	}

	@Test
	void ca08_16_autor_que_passa_a_ser_telefone_de_um_numero_descarta_a_resposta() {
		long beta = numeroBeta();
		jdbc.sql("UPDATE numero SET telefone = NULL WHERE id = ?").param(beta).update();
		grupo(GRUPO, true);
		cerebroQue(() -> jdbc.sql("UPDATE numero SET telefone = ? WHERE id = ?").params(MEMBRO.split("@")[0], beta).update(),
				"não pode sair");
		postar(msg(GRUPO, "G-1").participant(MEMBRO).texto("oi"));
		esperarCerebro(1);
		aquietar();
		assertThat(resultado.get()).isEqualTo(new Envio(false, null));
		assertThat(envios()).isEmpty();
		assertThat(log.tem("INFO", descartada("G-1"))).as(log.tudo()).isTrue();
	}

	@Test
	void ca08_16_autor_que_passa_a_ser_lid_de_um_numero_descarta_a_resposta() {
		long beta = numeroBeta();
		grupo(GRUPO, true);
		cerebroQue(() -> jdbc.sql("UPDATE numero SET bot_lid = ? WHERE id = ?").params(LID_ANONIMO, beta).update(), "não pode sair");
		postar(msg(GRUPO, "G-2").participant(LID_ANONIMO).texto("oi"));
		esperarCerebro(1);
		aquietar();
		assertThat(resultado.get().ok()).isFalse();
		assertThat(envios()).isEmpty();
		assertThat(log.tem("INFO", "descartada: ela é de outro número do bot")).isTrue();
	}

	@Test
	void ca08_16_falha_na_conferencia_tambem_descarta_e_loga_error() {
		autorizada(CLIENTE);
		cerebroQue(() -> PostgresDeTeste.tirarTabela("mensagem_enviada"), "não pode sair");
		postar(msg(CLIENTE, "W-FALHA").texto("oi"));
		esperarCerebro(1);
		esperarAte(() -> resultado.get() != null, 10);
		assertThat(resultado.get()).isEqualTo(new Envio(false, null));
		assertThat(evo.chamadas("sendtext")).as("sem conseguir conferir, não envia").isEmpty();
		assertThat(log.tem("ERROR", "Falha ao conferir a origem da mensagem W-FALHA")).as(log.tudo()).isTrue();
	}

	@Test
	void ca08_16_cada_envio_do_mesmo_tratamento_confere_de_novo() {
		long beta = numeroBeta();
		autorizada(CLIENTE);
		var primeiro = new AtomicReference<Envio>();
		cerebro.aoReceber(c -> {
			primeiro.set(c.contexto().canal().enviarTexto(CLIENTE, "um", c.contexto().conversa().id()));
			jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, 'W-META', NULL, "
					+ "'2026-10-01T00:00:00')").param(beta).update();
			resultado.set(c.contexto().canal().enviarTexto(CLIENTE, "dois", c.contexto().conversa().id()));
		});
		postar(msg(CLIENTE, "W-META").texto("oi"));
		esperarAte(() -> resultado.get() != null, 10);
		assertThat(primeiro.get().ok()).isTrue();
		assertThat(resultado.get().ok()).isFalse();
		assertThat(textosEnviados()).containsExactly("um");
	}

	// ---- ping-pong entre dois números ----

	private void espelhar(boolean imediato, String idDoRemetenteNoGrupo) {
		evo.antesDeResponderSendText((p, id) -> {
			String origem = p.caminho().substring(p.caminho().lastIndexOf('/') + 1);
			String destino = p.json().get("number").asString();
			String texto = p.json().get("text").asString();
			String idDeEntrega = imediato ? id : "FRESCO-" + id;
			Runnable entregar = () -> {
				String telefoneDeOrigem = donoDe(origem);
				for (String outra : new String[]{inst("teste"), inst("beta")}) {
					if (outra.equals(origem)) {
						continue;
					}
					if (destino.endsWith("@g.us")) {
						postar(outra, msg(destino, idDeEntrega)
								.participant(idDoRemetenteNoGrupo != null ? idDoRemetenteNoGrupo : telefoneDeOrigem).texto(texto));
					}
					else if (destino.equals(donoDe(outra))) {
						postar(outra, msg(telefoneDeOrigem, idDeEntrega).texto(texto));
					}
				}
				if (imediato) {
					postar(origem, msg(destino, id).deMim().texto(texto));
				}
			};
			if (imediato) {
				entregar.run();
				dormir(300);
			}
			else {
				entregas.add(Thread.ofVirtual().start(Propaga.run(() -> {
					dormir(500);
					entregar.run();
				})));
			}
		});
	}

	private String donoDe(String instancia) {
		var dono = evo.instancias().get(instancia);
		return dono == null || dono.ownerJid == null ? "" : String.valueOf(dono.ownerJid);
	}

	private void doisNumerosNoGrupo(boolean sempreSemTelefone) {
		long beta = numeroBeta();
		if (sempreSemTelefone) {
			jdbc.sql("UPDATE numero SET telefone = NULL WHERE id IN (?, ?)").params(idPrincipal, beta).update();
		}
		long agente = agenteAtivo();
		conversa(idPrincipal, GRUPO, "grupo", 1, "AGENTE", agente, 1, null);
		conversa(beta, GRUPO, "grupo", 1, "AGENTE", agente, 1, null);
		cerebro.aoReceber(c -> c.contexto().canal().enviarTexto(c.entrada().jid(), "resposta de " + c.contexto().numero().instancia(),
				c.contexto().conversa().id()));
	}

	private void humanoDiz(String id) {
		var m = msg(GRUPO, id).participant(MEMBRO).texto("bom dia");
		postar(inst("teste"), m);
		postar(inst("beta"), m);
	}

	// port: test_ca02_14_dois_numeros_no_mesmo_grupo_responder_sempre_sem_ping_pong
	@Test
	void ca08_16_grupo_com_responder_sempre_cada_numero_responde_uma_vez() {
		doisNumerosNoGrupo(false);
		espelhar(true, null);
		humanoDiz("HUMANO1");
		esperarEnvios(2);
		aquietar();
		assertThat(envios()).extracting(BaseDeEnvio.Enviado::instancia).containsExactlyInAnyOrder(inst("teste"), inst("beta"));
		assertThat(cerebro.chamadas()).hasSize(2);
		assertThat(locks.quantos()).isZero();
	}

	// port: test_ca02_14_v2_grupo_lid_only_sem_alt_sem_bot_lid_barrado_pelo_key_id e _corrida_entrega_antes_do_registro_lid_only
	@Test
	void ca08_16_grupo_com_autor_lid_sem_remote_jid_alt_cada_numero_responde_uma_vez() {
		doisNumerosNoGrupo(false);
		jdbc.sql("UPDATE numero SET telefone = NULL").update();
		espelhar(true, LID_ANONIMO);
		humanoDiz("HUMANO-LID");
		esperarEnvios(2);
		aquietar();
		assertThat(envios()).hasSize(2);
		assertThat(cerebro.chamadas()).hasSize(2);
	}

	// port: test_ca02_14_individual_entre_dois_numeros
	@Test
	void ca08_16_individual_entre_dois_numeros_so_uma_resposta_e_nenhum_tratamento_no_outro() {
		long beta = numeroBeta();
		long a = autorizadaEm(idPrincipal, JID2);
		autorizadaEm(beta, JID1);
		espelhar(true, null);
		cerebro.aoReceber(c -> c.contexto().canal().enviarTexto(c.entrada().jid(), "não deveria", c.contexto().conversa().id()));
		semearLembrete(a, "oi número 2", agoraMais(-60));
		lembretes.verificarUmaVez();
		esperarEnvios(1);
		aquietar();
		assertThat(envios()).hasSize(1);
		assertThat(cerebro.chamadas()).isEmpty();
	}

	@org.springframework.beans.factory.annotation.Autowired
	private br.com.confirmia.assistente.agentes.DisparoDeLembretes lembretes;

	// port: test_ca02_14_ping_pong_com_canal_real_e_telefones_descobertos
	@Test
	void ca08_16_telefones_descobertos_pelo_fetch_instances_cada_numero_responde_uma_vez() {
		doisNumerosNoGrupo(true);
		evo.instancia(inst("teste"), "open", JID1);
		evo.instancia(inst("beta"), "open", JID2);
		espelhar(true, null);
		var humano = msg(GRUPO, "HUMANO1").participant(MEMBRO).texto("bom dia");
		postar(inst("teste"), humano);
		// a resposta do 1 chega ao 2 antes de o 2 ter atendido qualquer coisa
		esperarEnvios(1);
		aquietar();
		postar(inst("beta"), humano);
		esperarEnvios(2);
		aquietar();
		assertThat(envios()).hasSize(2);
		assertThat(cerebro.chamadas()).hasSize(2);
		assertThat(jdbc.sql("SELECT telefone FROM numero WHERE instancia = ?").param(inst("teste")).query(String.class).single()).isEqualTo(TEL1);
		assertThat(jdbc.sql("SELECT telefone FROM numero WHERE instancia = ?").param(inst("beta")).query(String.class).single()).isEqualTo(TEL2);
		int antes = evo.chamadas("fetch").size();
		postar(inst("teste"), msg(GRUPO).participant(MEMBRO).texto("e aí"));
		esperarCerebro(3);
		assertThat(evo.chamadas("fetch")).hasSize(antes);
	}

	// port: test_ca02_14_controle_sem_o_filtro_o_cenario_vira_ping_pong
	@Test
	void ca08_16_controle_a_mesma_falsa_com_id_novo_e_autor_desconhecido_vira_ping_pong() {
		doisNumerosNoGrupo(false);
		jdbc.sql("UPDATE numero SET telefone = NULL").update();
		var limite = new java.util.concurrent.atomic.AtomicInteger();
		cerebro.aoReceber(c -> {
			if (limite.incrementAndGet() <= 8) {
				c.contexto().canal().enviarTexto(c.entrada().jid(), "resposta " + limite.get(), c.contexto().conversa().id());
			}
		});
		espelhar(false, LID_ANONIMO);
		postar(inst("teste"), msg(GRUPO, "HUMANO-CTRL").participant(MEMBRO).texto("bom dia"));
		esperarAte(() -> envios().size() >= 5, 30);
		assertThat(envios().size()).as("sem nada que reconheça o bot, o cenário reproduz o loop").isGreaterThan(2);
	}
}
