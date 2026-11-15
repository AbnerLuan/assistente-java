package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * CA03.9 (PESSOAL): jid sem conversa no número vira pendente (grupo/individual; apelido = pushName passado por
 * whatsapp.limpar_nome, só em individual); fromMe sem conversa não vira pendente; a mesma conversa em outro número não
 * conta. Fonte: roteamento.py:384-399, db.py:299-310, whatsapp.py:73-86. Os valores esperados do limpar_nome foram
 * fixados executando whatsapp.limpar_nome do .venv do Python (por stdin, sem importar main).
 */
@Timeout(60)
class PendenteDoWebhookTest extends BaseDaConversa {

	static Stream<Arguments> nomes() {
		return Stream.of(
				Arguments.of("Fulano", "Fulano"),
				Arguments.of("Bel\nTeste\u0000\t x", "Bel Teste x"),
				Arguments.of("  Z\u00e9\u00a0\u00a0Silva  ", "Z\u00e9 Silva"),
				Arguments.of("\uD83D\uDE00\uD83D\uDE00 Ana", "\uD83D\uDE00\uD83D\uDE00 Ana"),
				Arguments.of("Maria \uD83C\uDF08 Souza", "Maria \uD83C\uDF08 Souza"),
				// cabeçalho de fala forjado: [ ] ( ) : e reticências viram espaço
				Arguments.of("[10:00] (\u20261234) Fulano:", "10 00 1234 Fulano"),
				// letras de largura total viram as comuns (NFKC)
				Arguments.of("\uff21\uff22\uff23", "ABC"),
				// os juntores de emoji composto (ZWJ/ZWNJ) ficam
				Arguments.of("x\u200dy\u200cz", "x\u200dy\u200cz"),
				// o unicode do Python: controle vira espaço e colapsa
				Arguments.of("Z\u00e9 \uD83D\uDE80 \u0000 \u0645\u0631\u062d\u0628\u0627", "Z\u00e9 \uD83D\uDE80 \u0645\u0631\u062d\u0628\u0627"),
				// o tamanho: 60 caracteres (pontos de código, não unidades UTF-16)
				Arguments.of("N".repeat(100), "N".repeat(60)),
				Arguments.of("N".repeat(59) + "\uD83C\uDF08" + "x".repeat(10), "N".repeat(59) + "\uD83C\uDF08"),
				Arguments.of("N".repeat(10_000), "N".repeat(60)));
	}

	@ParameterizedTest
	@MethodSource("nomes")
	void ca03_9_individual_sem_conversa_vira_pendente_com_o_apelido_limpo(String push, String esperado) {
		postar(msg(CLIENTE).push(push));
		esperarAte(() -> conversasDe(idDoPrincipal, CLIENTE) == 1, 10);
		var c = conversa(idDoPrincipal, CLIENTE);
		assertThat(c.get("apelido")).isEqualTo(esperado);
		assertThat(c.get("tipo_jid")).isEqualTo("individual");
		assertThat(c.get("autorizada")).isEqualTo(0);
		// port: test_unicode_no_push_name_de_pendente, test_jid_desconhecido_vira_pendente_sem_chamar_nada
	}

	static Stream<Object> nomesQueViramNulo() {
		return Stream.of("", "   ", "\n\t", "\u0000\u0001\u0002\n\t\r\u007f", "\u2028\u2029\u00a0", "\u2800\u3164", "\u2800");
	}

	@ParameterizedTest
	@MethodSource("nomesQueViramNulo")
	void ca03_9_pushname_que_limpa_para_vazio_deixa_o_apelido_nulo(String push) {
		postar(msg(CLIENTE).push(push));
		esperarAte(() -> conversasDe(idDoPrincipal, CLIENTE) == 1, 10);
		assertThat(conversa(idDoPrincipal, CLIENTE).get("apelido")).isNull();
	}

	static Stream<Object> pushesQueNaoSaoTexto() {
		return Stream.of(Map.of("x", 1), 12345, List.of("a"), true);
	}

	@ParameterizedTest
	@MethodSource("pushesQueNaoSaoTexto")
	void ca03_9_pushname_que_nao_e_texto_vira_pendente_sem_apelido(Object push) {
		postar(msg(CLIENTE).push(push));
		esperarAte(() -> conversasDe(idDoPrincipal, CLIENTE) == 1, 10);
		assertThat(conversa(idDoPrincipal, CLIENTE).get("apelido")).isNull();
		// port: test_push_name_e_timestamp_com_tipo_errado
	}

	@Test
	void ca03_9_pushname_nulo_ou_ausente_vira_pendente_sem_apelido() {
		postar(msg(CLIENTE).push(null));
		postar(msg(TERCEIRO).semPush());
		esperarAte(() -> conversasDe(idDoPrincipal, CLIENTE) == 1 && conversasDe(idDoPrincipal, TERCEIRO) == 1, 10);
		assertThat(conversa(idDoPrincipal, CLIENTE).get("apelido")).isNull();
		assertThat(conversa(idDoPrincipal, TERCEIRO).get("apelido")).isNull();
	}

	@Test
	void ca03_9_pendente_nao_chama_o_tratador_e_nasce_nao_autorizada_sem_destino() {
		postar(msg(CLIENTE, "WAUM").push("Z\u00e9"));
		esperarAte(() -> conversasDe(idDoPrincipal, CLIENTE) == 1, 10);
		aquietar();
		var c = conversa(idDoPrincipal, CLIENTE);
		assertThat(c.get("autorizada")).isEqualTo(0);
		assertThat(c.get("destino_tipo")).isNull();
		assertThat(c.get("destino_id")).isNull();
		assertThat(c.get("destino_modulo")).isNull();
		assertThat(c.get("apelido")).isEqualTo("Z\u00e9");
		assertThat(c.get("criada_em")).isNotNull();
		assertThat(c.get("ultima_mensagem_em")).isNotNull();
		assertThat(registro.recebidas()).isEmpty();
		// port: test_jid_desconhecido_vira_pendente_sem_chamar_nada
	}

	@Test
	void ca03_9_pendente_herda_o_destino_padrao_do_numero() {
		jdbc.sql("UPDATE numero SET destino_padrao_tipo = 'MODULO', destino_padrao_modulo = 'atendimento' WHERE id = ?")
			.param(idDoPrincipal).update();
		postar(msg(CLIENTE));
		esperarAte(() -> conversasDe(idDoPrincipal, CLIENTE) == 1, 10);
		var c = conversa(idDoPrincipal, CLIENTE);
		assertThat(c.get("destino_tipo")).isEqualTo("MODULO");
		assertThat(c.get("destino_modulo")).isEqualTo("atendimento");
		assertThat(c.get("autorizada")).isEqualTo(0);
	}

	@Test
	void ca03_9_grupo_sem_conversa_vira_pendente_grupo_sem_apelido() {
		postar(msg(GRUPO).participant(HUMANO).push("Membro"));
		esperarAte(() -> conversasDe(idDoPrincipal, GRUPO) == 1, 10);
		var c = conversa(idDoPrincipal, GRUPO);
		assertThat(c.get("tipo_jid")).isEqualTo("grupo");
		assertThat(c.get("apelido")).isNull(); // o pushName é de quem falou, não do grupo
		assertThat(c.get("autorizada")).isEqualTo(0);
		aquietar();
		assertThat(registro.recebidas()).isEmpty();
		// port: test_grupo_desconhecido_vira_pendente_sem_apelido
	}

	@Test
	void ca03_9_lid_com_alt_vira_pendente_do_jid_resolvido() {
		postar(msg("99999@lid").chave("remoteJidAlt", CLIENTE));
		esperarAte(() -> conversasDe(idDoPrincipal, CLIENTE) == 1, 10);
		assertThat(conversasDe(idDoPrincipal, "99999@lid")).isZero();
		assertThat(conversa(idDoPrincipal, CLIENTE).get("autorizada")).isEqualTo(0);
		// port: test_jid_desconhecido_lid_com_alt
	}

	@Test
	void ca03_9_mensagem_repetida_do_mesmo_jid_nao_duplica_nem_muda_o_apelido() {
		postar(msg(CLIENTE).push("Primeiro"));
		esperarAte(() -> conversasDe(idDoPrincipal, CLIENTE) == 1, 10);
		postar(msg(CLIENTE).push("Segundo"));
		aquietar();
		assertThat(conversasDe(idDoPrincipal, CLIENTE)).isEqualTo(1);
		assertThat(conversa(idDoPrincipal, CLIENTE).get("apelido")).isEqualTo("Primeiro");
		// port: test_jid_desconhecido_repetido_nao_duplica_nem_muda
	}

	@Test
	void ca03_9_fromMe_sem_conversa_nao_vira_pendente() {
		postar(msg(TERCEIRO).deMim());
		postar(msg(GRUPO).deMim());
		aquietar();
		assertThat(conversasDe(idDoPrincipal, TERCEIRO)).isZero();
		assertThat(conversasDe(idDoPrincipal, GRUPO)).isZero();
		assertThat(registro.recebidas()).isEmpty();
		// port: test_ca02_4_fromme_sem_registro_tambem_ignorado_e_sem_pendente
	}

	@Test
	void ca03_9_a_mesma_conversa_em_outro_numero_nao_conta() {
		long b = numeroB();
		semearConversa(b, CLIENTE);
		postar(msg(CLIENTE).push("Cli"));
		esperarAte(() -> conversasDe(idDoPrincipal, CLIENTE) == 1, 10);
		aquietar();
		assertThat(registro.recebidas()).as("a conversa do b não autoriza o tratamento no principal").isEmpty();
		assertThat(conversa(idDoPrincipal, CLIENTE).get("autorizada")).isEqualTo(0);
		// o do b não foi tocado
		assertThat(conversasDe(b, CLIENTE)).isEqualTo(1);
		assertThat(conversa(b, CLIENTE).get("apelido")).isNull();
	}

	@Test
	void ca03_9_o_mesmo_jid_chegando_em_dois_numeros_vira_uma_pendente_em_cada() {
		long b = numeroB();
		postar("teste", msg(CLIENTE).push("No principal"));
		postar("b", msg(CLIENTE).push("No b"));
		esperarAte(() -> conversasDe(idDoPrincipal, CLIENTE) == 1 && conversasDe(b, CLIENTE) == 1, 10);
		assertThat(conversa(idDoPrincipal, CLIENTE).get("apelido")).isEqualTo("No principal");
		assertThat(conversa(b, CLIENTE).get("apelido")).isEqualTo("No b");
	}

	@Test
	void ca03_9_pendente_so_olha_o_numero_nunca_o_jid_sozinho() {
		// garantia 3: nenhuma query filtra só por jid
		long b = numeroB();
		semearConversa(b, CLIENTE);
		semearConversa(idDoPrincipal, TERCEIRO);
		postar("teste", msg(CLIENTE));
		esperarAte(() -> conversasDe(idDoPrincipal, CLIENTE) == 1, 10);
		assertThat(jdbc.sql("SELECT count(*) FROM conversa WHERE jid = ?").param(CLIENTE).query(Integer.class).single())
			.isEqualTo(2);
	}

	@Test
	void ca03_9_vinte_entregas_simultaneas_de_jid_novo_dao_uma_pendente() throws Exception {
		var tarefas = new ArrayList<java.util.function.Supplier<Object>>();
		for (int i = 0; i < 20; i++) {
			String id = "WANOVO" + i;
			tarefas.add(() -> postar(msg(CLIENTE, id).push("Novo")));
		}
		emParalelo(tarefas);
		esperarAte(() -> conversasDe(idDoPrincipal, CLIENTE) >= 1, 10);
		aquietar();
		assertThat(conversasDe(idDoPrincipal, CLIENTE)).isEqualTo(1);
		assertThat(registro.recebidas().stream().filter(m -> CLIENTE.equals(m.jid())).count())
			.as("as que passaram depois da pendente existir vão ao tratador, nenhuma duplica a conversa")
			.isLessThanOrEqualTo(20);
		// port: test_dedupe_20_simultaneos_de_jid_novo_uma_pendente
	}

	@Test
	void ca03_9_vinte_entregas_do_mesmo_id_dao_uma_pendente_e_um_evento() throws Exception {
		var tarefas = new ArrayList<java.util.function.Supplier<Object>>();
		for (int i = 0; i < 20; i++) {
			tarefas.add(() -> postar(msg(CLIENTE, "NOVO").push("Novo")));
		}
		emParalelo(tarefas);
		esperarAte(() -> conversasDe(idDoPrincipal, CLIENTE) == 1, 10);
		aquietar();
		assertThat(conversasDe(idDoPrincipal, CLIENTE)).isEqualTo(1);
		assertThat(eventosRegistrados(idDoPrincipal, "NOVO")).isEqualTo(1);
		assertThat(registro.recebidas()).isEmpty();
		// port: test_dedupe_20_simultaneos_de_jid_novo_uma_pendente (o payload é o mesmo, id NOVO)
	}

	@Test
	void ca03_9_conversa_existente_nao_vira_pendente_e_chega_ao_tratador_com_o_jid_e_o_numero() {
		long c = semearConversa(idDoPrincipal, CLIENTE);
		postar(msg(CLIENTE, "WAEXISTE").push("Outro Nome"));
		esperarAte(() -> registro.ids().size() == 1, 10);
		var m = registro.recebidas().get(0);
		assertThat(m.conversaId()).isEqualTo(c);
		assertThat(m.numeroId()).isEqualTo(idDoPrincipal);
		assertThat(m.jid()).isEqualTo(CLIENTE);
		assertThat(m.waMsgId()).isEqualTo("WAEXISTE");
		assertThat(m.deMim()).isFalse();
		assertThat(conversasDe(idDoPrincipal, CLIENTE)).isEqualTo(1);
		assertThat(conversa(idDoPrincipal, CLIENTE).get("apelido")).isNull();
	}
}
