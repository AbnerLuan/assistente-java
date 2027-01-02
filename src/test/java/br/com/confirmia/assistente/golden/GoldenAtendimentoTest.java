package br.com.confirmia.assistente.golden;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.test.context.TestPropertySource;

/** CA22c.3, CA22c.4 e CA22c.5 no perfil ATENDIMENTO. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true"})
class GoldenAtendimentoTest extends GoldenBase {

	private static final String A = "/api/atendimento";
	private static final String INEX = INEXISTENTE;

	@Override
	String perfil() {
		return "atendimento";
	}

	@Override
	String prefixoDaInstancia() {
		return "atend-sintetica";
	}

	@Override
	Map<String, String> gets() {
		var m = RotasComuns.gets();
		// Spec U3, D10: no ATENDIMENTO a raiz redireciona (vai para excluidas) e a saúde é /saude
		m.remove("/");
		m.put("/saude", "/saude");
		m.put(A + "/aguardando", A + "/aguardando");
		m.put(A + "/assistente", A + "/assistente");
		m.put(A + "/assistente/fios", A + "/assistente/fios");
		m.put(A + "/assistente/fios/{fio_id}", A + "/assistente/fios/fio-sintetico-1");
		m.put(A + "/comandos", A + "/comandos");
		m.put("/api/cliente/inicio", "/api/cliente/inicio");
		m.put("/api/cliente/painel", "/api/cliente/painel");
		// Spec O, O4: os indicadores do painel do cliente, o CSV e o por atendente (o dono do golden é o responsável)
		m.put("/api/cliente/indicadores", "/api/cliente/indicadores");
		m.put("/api/cliente/indicadores.csv", "/api/cliente/indicadores.csv");
		m.put("/api/cliente/indicadores/por-atendente", "/api/cliente/indicadores/por-atendente");
		m.put(A + "/conversas", A + "/conversas");
		m.put(A + "/conversas/{conversa_id}", A + "/conversas/1");
		m.put(A + "/conversas/{conversa_id}/mensagens", A + "/conversas/1/mensagens");
		m.put(A + "/conversas/{conversa_id}/memoria", A + "/conversas/1/memoria");
		m.put(A + "/numeros/{numero_id}/memoria", A + "/numeros/1/memoria");
		m.put(A + "/envios", A + "/envios");
		m.put(A + "/envios/{id}", A + "/envios/1");
		m.put(A + "/indicadores", A + "/indicadores");
		m.put(A + "/indicadores.csv", A + "/indicadores.csv");
		m.put(A + "/indicadores/sem-resposta", A + "/indicadores/sem-resposta");
		m.put(A + "/integracao", A + "/integracao");
		m.put(A + "/modos", A + "/modos");
		m.put(A + "/numeros/resumo", A + "/numeros/resumo");
		m.put(A + "/numeros/{numero_id}/bloqueios", A + "/numeros/1/bloqueios");
		m.put(A + "/numeros/{numero_id}/ignorados", A + "/numeros/1/ignorados");
		m.put(A + "/numeros/{numero_id}/config", A + "/numeros/1/config");
		m.put(A + "/numeros/{numero_id}/custos", A + "/numeros/1/custos");
		m.put(A + "/numeros/{numero_id}/grupos", A + "/numeros/1/grupos");
		m.put(A + "/sugestoes", A + "/sugestoes");
		m.put(A + "/sugestoes/resumo", A + "/sugestoes/resumo");
		return m;
	}

	@Override
	List<Erro> erros() {
		var l = new ArrayList<>(RotasComuns.erros());
		l.add(new Erro("POST " + A + "/assistente/perguntar", "422", "POST", A + "/assistente/perguntar", "{}"));
		l.add(new Erro("GET " + A + "/assistente/fios/{fio_id}", "404", "GET", A + "/assistente/fios/fio-inexistente", null));
		l.add(new Erro("DELETE " + A + "/contatos/{numero_id}/{jid}", "404", "DELETE",
				A + "/contatos/" + INEX + "/5500000000002@s.whatsapp.net", null));
		// VR: com a chave assistente.retomada.ativo desligada (o padrão), as duas rotas da retomada respondem 404 como se não existissem
		l.add(new Erro("GET " + A + "/numeros/{numero_id}/retomada", "404", "GET", A + "/numeros/1/retomada", null));
		l.add(new Erro("PUT " + A + "/numeros/{numero_id}/retomada", "404", "PUT", A + "/numeros/1/retomada", "{}"));
		// VE: com a chave assistente.modelo-de-nicho.ativo desligada (o padrão), as duas rotas do modelo do nicho respondem 404
		l.add(new Erro("GET " + A + "/nichos", "404", "GET", A + "/nichos", null));
		l.add(new Erro("POST " + A + "/numeros/{numero_id}/modelo", "404", "POST", A + "/numeros/1/modelo", "{\"nicho\":\"estetica\"}"));
		l.add(new Erro("GET " + A + "/conversas/{conversa_id}", "404", "GET", A + "/conversas/" + INEX, null));
		l.add(new Erro("POST " + A + "/conversas/{conversa_id}/estado", "422", "POST", A + "/conversas/1/estado", "{}"));
		l.add(new Erro("POST " + A + "/conversas/{conversa_id}/estado", "404", "POST", A + "/conversas/" + INEX + "/estado",
				"{\"estado\":\"humano\"}"));
		l.add(new Erro("GET " + A + "/conversas/{conversa_id}/mensagens", "404", "GET", A + "/conversas/" + INEX + "/mensagens", null));
		l.add(new Erro("POST " + A + "/conversas/{conversa_id}/mensagens", "422", "POST", A + "/conversas/1/mensagens", "{}"));
		l.add(new Erro("POST " + A + "/conversas/{conversa_id}/mensagens", "404", "POST", A + "/conversas/" + INEX + "/mensagens",
				"{\"chave\":\"3f2b8c1e-5d4a-4b7e-9a10-0123456789ab\",\"texto\":\"oi\"}"));
		l.add(new Erro("GET " + A + "/conversas/{conversa_id}/mensagens/{mensagem_id}/imagem", "404", "GET",
				A + "/conversas/1/mensagens/" + INEX + "/imagem", null));
		l.add(new Erro("POST " + A + "/envios", "422", "POST", A + "/envios", "{}"));
		l.add(new Erro("POST " + A + "/envios/previa", "422", "POST", A + "/envios/previa", "{}"));
		l.add(new Erro("GET " + A + "/envios/{id}", "404", "GET", A + "/envios/" + INEX, null));
		l.add(new Erro("POST " + A + "/envios/{id}/cancelar", "404", "POST", A + "/envios/" + INEX + "/cancelar", null));
		l.add(new Erro("POST " + A + "/envios/{id}/pausar", "404", "POST", A + "/envios/" + INEX + "/pausar", null));
		l.add(new Erro("POST " + A + "/envios/{id}/retomar", "404", "POST", A + "/envios/" + INEX + "/retomar", null));
		// Sem corpo: o teste só chama o endpoint da empresa; sem endpoint configurado no servidor é o 409
		l.add(new Erro("POST " + A + "/integracao/testar", "sem-endpoint", "POST", A + "/integracao/testar", null));
		l.add(new Erro("GET " + A + "/numeros/{numero_id}/bloqueios", "404", "GET", A + "/numeros/" + INEX + "/bloqueios", null));
		l.add(new Erro("POST " + A + "/numeros/{numero_id}/bloqueios", "422", "POST", A + "/numeros/1/bloqueios", "{}"));
		l.add(new Erro("GET " + A + "/numeros/{numero_id}/ignorados", "404", "GET", A + "/numeros/" + INEX + "/ignorados", null));
		l.add(new Erro("POST " + A + "/numeros/{numero_id}/ignorados", "422", "POST", A + "/numeros/1/ignorados", "{\"contato\":\"123\"}"));
		l.add(new Erro("POST " + A + "/numeros/{numero_id}/ignorados", "404", "POST", A + "/numeros/" + INEX + "/ignorados",
				"{\"contato\":\"(42) 99999-0001\"}"));
		l.add(new Erro("DELETE " + A + "/numeros/{numero_id}/ignorados/{contato}", "404", "DELETE", A + "/numeros/1/ignorados/5599999999999", null));
		l.add(new Erro("PUT " + A + "/conversas/{conversa_id}/configuracao", "422", "PUT", A + "/conversas/1/configuracao", "{}"));
		l.add(new Erro("PUT " + A + "/conversas/{conversa_id}/configuracao", "404", "PUT", A + "/conversas/" + INEX + "/configuracao",
				"{\"ia_responde\":false}"));
		// Spec M: a memória do contato (a chave assistente.memoria-do-contato.ativo desligada, o padrão: ler e apagar valem; escrever é 404)
		l.add(new Erro("PUT " + A + "/conversas/{conversa_id}/memoria", "422", "PUT", A + "/conversas/1/memoria", "{}"));
		l.add(new Erro("PUT " + A + "/conversas/{conversa_id}/memoria", "404", "PUT", A + "/conversas/" + INEX + "/memoria", "{\"sobre\":\"gosta de terça\"}"));
		l.add(new Erro("PUT " + A + "/conversas/{conversa_id}/memoria", "desligada", "PUT", A + "/conversas/1/memoria", "{\"sobre\":\"gosta de terça\"}"));
		l.add(new Erro("GET " + A + "/conversas/{conversa_id}/memoria", "404", "GET", A + "/conversas/" + INEX + "/memoria", null));
		l.add(new Erro("DELETE " + A + "/conversas/{conversa_id}/memoria", "404", "DELETE", A + "/conversas/" + INEX + "/memoria", null));
		l.add(new Erro("POST " + A + "/conversas/{conversa_id}/memoria/fatos", "422", "POST", A + "/conversas/1/memoria/fatos", "{}"));
		l.add(new Erro("POST " + A + "/conversas/{conversa_id}/memoria/fatos", "404", "POST", A + "/conversas/" + INEX + "/memoria/fatos",
				"{\"texto\":\"gosta de terça\"}"));
		l.add(new Erro("POST " + A + "/conversas/{conversa_id}/memoria/fatos", "desligada", "POST", A + "/conversas/1/memoria/fatos",
				"{\"texto\":\"gosta de terça\"}"));
		l.add(new Erro("PUT " + A + "/conversas/{conversa_id}/memoria/fatos/{fato_id}", "422", "PUT", A + "/conversas/1/memoria/fatos/1", "{}"));
		l.add(new Erro("PUT " + A + "/conversas/{conversa_id}/memoria/fatos/{fato_id}", "404", "PUT", A + "/conversas/" + INEX + "/memoria/fatos/1",
				"{\"texto\":\"gosta de terça\"}"));
		l.add(new Erro("DELETE " + A + "/conversas/{conversa_id}/memoria/fatos/{fato_id}", "404", "DELETE", A + "/conversas/1/memoria/fatos/" + INEX, null));
		l.add(new Erro("GET " + A + "/numeros/{numero_id}/memoria", "404", "GET", A + "/numeros/" + INEX + "/memoria", null));
		l.add(new Erro("PUT " + A + "/numeros/{numero_id}/memoria", "422", "PUT", A + "/numeros/1/memoria", "{}"));
		l.add(new Erro("PUT " + A + "/numeros/{numero_id}/memoria", "404", "PUT", A + "/numeros/" + INEX + "/memoria", "{\"lembrar\":false}"));
		l.add(new Erro("PUT " + A + "/numeros/{numero_id}/memoria", "desligada", "PUT", A + "/numeros/1/memoria", "{\"lembrar\":true}"));
		l.add(new Erro("DELETE " + A + "/numeros/{numero_id}/bloqueios/{jid}", "404", "DELETE",
				A + "/numeros/1/bloqueios/5599999999999@s.whatsapp.net", null));
		l.add(new Erro("GET " + A + "/numeros/{numero_id}/config", "404", "GET", A + "/numeros/" + INEX + "/config", null));
		l.add(new Erro("PUT " + A + "/numeros/{numero_id}/config", "422", "PUT", A + "/numeros/1/config", "{\"modo\":\"inexistente\"}"));
		l.add(new Erro("PUT " + A + "/numeros/{numero_id}/config", "404", "PUT", A + "/numeros/" + INEX + "/config", "{}"));
		l.add(new Erro("GET " + A + "/numeros/{numero_id}/custos", "404", "GET", A + "/numeros/" + INEX + "/custos", null));
		l.add(new Erro("GET " + A + "/numeros/{numero_id}/grupos", "404", "GET", A + "/numeros/" + INEX + "/grupos", null));
		l.add(new Erro("POST " + A + "/sugestoes/{pedido_id}/avaliacao", "422", "POST", A + "/sugestoes/1/avaliacao", "{}"));
		l.add(new Erro("POST " + A + "/sugestoes/{pedido_id}/avaliacao", "404", "POST", A + "/sugestoes/" + INEX + "/avaliacao",
				"{\"avaliacao\":\"boa\"}"));
		// Spec AG2: com a chave assistente.agenda.ativo desligada (o padrão) e a função agenda desligada, as nove rotas de configurar a agenda respondem 404 antes de ler qualquer tabela dela
		String ag = "/api/cliente/agenda";
		l.add(new Erro("GET " + ag + "/configuracao", "404", "GET", ag + "/configuracao", null));
		l.add(new Erro("PUT " + ag + "/configuracao", "404", "PUT", ag + "/configuracao", "{}"));
		l.add(new Erro("POST " + ag + "/recursos", "404", "POST", ag + "/recursos", "{\"tipo\":\"profissional\",\"nome\":\"Carla\"}"));
		l.add(new Erro("PUT " + ag + "/recursos/{id}", "404", "PUT", ag + "/recursos/1", "{}"));
		l.add(new Erro("POST " + ag + "/servicos", "404", "POST", ag + "/servicos", "{\"nome\":\"Corte\",\"duracao_min\":30}"));
		l.add(new Erro("PUT " + ag + "/servicos/{id}", "404", "PUT", ag + "/servicos/1", "{}"));
		l.add(new Erro("POST " + ag + "/servicos/sugestao", "404", "POST", ag + "/servicos/sugestao", null));
		l.add(new Erro("POST " + ag + "/ligar", "404", "POST", ag + "/ligar", null));
		l.add(new Erro("POST " + ag + "/desligar", "404", "POST", ag + "/desligar", null));
		// Spec AG7: o grupo da equipe, os avisos e os telefones do dono também respondem 404 com a agenda desligada
		l.add(new Erro("GET " + ag + "/numeros/{numero_id}/grupos", "404", "GET", ag + "/numeros/1/grupos", null));
		l.add(new Erro("GET " + ag + "/numeros/{numero_id}/grupo", "404", "GET", ag + "/numeros/1/grupo", null));
		l.add(new Erro("PUT " + ag + "/numeros/{numero_id}/grupo", "404", "PUT", ag + "/numeros/1/grupo", "{\"grupo_jid\":null}"));
		l.add(new Erro("GET " + ag + "/avisos", "404", "GET", ag + "/avisos", null));
		l.add(new Erro("PUT " + ag + "/avisos", "404", "PUT", ag + "/avisos", "{}"));
		l.add(new Erro("POST " + ag + "/avisos/telefones", "404", "POST", ag + "/avisos/telefones", "{\"telefone\":\"5500000000001\"}"));
		l.add(new Erro("PUT " + ag + "/avisos/telefones/{id}", "404", "PUT", ag + "/avisos/telefones/1", "{\"opera\":true}"));
		l.add(new Erro("DELETE " + ag + "/avisos/telefones/{id}", "404", "DELETE", ag + "/avisos/telefones/1", null));
		// Spec AG3: o calendário. Com a chave desligada e a função agenda desligada, as 16 rotas respondem 404 antes de ler qualquer tabela da agenda (CAG3.16, CAG3.17)
		l.add(new Erro("GET " + ag, "404", "GET", ag, null));
		l.add(new Erro("GET " + ag + "/compromissos", "404", "GET", ag + "/compromissos?de=2026-10-01&ate=2026-10-02", null));
		l.add(new Erro("GET " + ag + "/bloqueios", "404", "GET", ag + "/bloqueios?de=2026-10-01&ate=2026-10-02", null));
		l.add(new Erro("GET " + ag + "/horarios", "404", "GET", ag + "/horarios?servico_id=1&data=2026-10-01", null));
		l.add(new Erro("GET " + ag + "/hoje", "404", "GET", ag + "/hoje", null));
		// Spec AG5: o relatório de faltas também responde 404 com a agenda desligada
		l.add(new Erro("GET " + ag + "/faltas", "404", "GET", ag + "/faltas?de=2026-10-01&ate=2026-10-02", null));
		// Spec AG6: a lista de espera também responde 404 com a agenda desligada
		l.add(new Erro("GET " + ag + "/espera", "404", "GET", ag + "/espera", null));
		l.add(new Erro("POST " + ag + "/espera", "404", "POST", ag + "/espera", "{}"));
		l.add(new Erro("DELETE " + ag + "/espera/{id}", "404", "DELETE", ag + "/espera/1", null));
		l.add(new Erro("POST " + ag + "/compromissos/previa", "404", "POST", ag + "/compromissos/previa", "{}"));
		l.add(new Erro("POST " + ag + "/compromissos", "404", "POST", ag + "/compromissos", "{}"));
		l.add(new Erro("POST " + ag + "/compromissos/{id}/mover", "404", "POST", ag + "/compromissos/1/mover", "{}"));
		l.add(new Erro("POST " + ag + "/compromissos/{id}/cancelar", "404", "POST", ag + "/compromissos/1/cancelar", "{}"));
		l.add(new Erro("POST " + ag + "/compromissos/{id}/aprovar", "404", "POST", ag + "/compromissos/1/aprovar", null));
		l.add(new Erro("POST " + ag + "/compromissos/{id}/confirmar", "404", "POST", ag + "/compromissos/1/confirmar", null));
		l.add(new Erro("POST " + ag + "/compromissos/{id}/atendido", "404", "POST", ag + "/compromissos/1/atendido", null));
		l.add(new Erro("POST " + ag + "/compromissos/{id}/falta", "404", "POST", ag + "/compromissos/1/falta", null));
		l.add(new Erro("POST " + ag + "/bloqueios/previa", "404", "POST", ag + "/bloqueios/previa", "{}"));
		l.add(new Erro("POST " + ag + "/bloqueios", "404", "POST", ag + "/bloqueios", "{}"));
		l.add(new Erro("DELETE " + ag + "/bloqueios/{id}", "404", "DELETE", ag + "/bloqueios/1", null));
		l.add(new Erro("POST /gateway/retorno", "sem-gateway", "POST", "/gateway/retorno", "{}"));
		l.add(new Erro("POST /gateway/retorno/", "404", "POST", "/gateway/retorno/", "{}"));
		return l;
	}

	@Override
	Map<String, String> excluidas() {
		var m = new TreeMap<>(RotasComuns.excluidas());
		m.remove("GET /api/docs/integracao");
		m.put("GET /api/docs/integracao", "devolve markdown (arquivo de docs/), não JSON");
		// Spec U3, D10: as portas da raiz são redirects 302 sem corpo (cobertos por PortasDoAtendimentoTest)
		m.put("GET " + A + "/numeros/{numero_id}/contexto",
				"devolve o system montado com o texto das regras fixas publicadas (conteúdo que muda por publicação); coberto por IaEmCamadasTest");
		m.put("GET " + A + "/numeros/{numero_id}/agente",
				"estado do agente do número para a equipe (depende do modelo publicado e da auditoria); coberto por AgenteDoClienteTest");
		m.put("POST " + A + "/numeros/{numero_id}/agente/aplicar", "ação da equipe sem equivalente no Python; coberto por AgenteDoClienteTest");
		m.put("GET /api/equipe/clientes/{id}/acessos", "acessos do cliente para a equipe (histórico com quem e quando); coberto por AcessosDoClienteTest");
		m.put("PUT /api/equipe/clientes/{id}/acessos/{funcao}", "ação da equipe sem equivalente no Python; coberto por AcessosDoClienteTest");
		m.put("GET /api/equipe/clientes/{id}/logs", "leitura da equipe sem equivalente no Python (logs de um cliente); coberto por LogsEntreClientesTest");
		m.put("GET /api/equipe/clientes/{id}/auditoria",
				"leitura da equipe sem equivalente no Python (auditoria de um cliente); coberto por LogsEntreClientesTest");
		m.put("GET /", "x-compat: redirect 302 sem corpo para /admin/ (PortasDoAtendimentoTest)");
		m.put("GET /cadastro", "x-compat: redirect 302 sem corpo para /admin/cadastro (PortasDoAtendimentoTest)");
		m.put("GET /login", "x-compat: redirect 302 sem corpo para /admin/login (PortasDoAtendimentoTest)");
		m.put("GET /termos/{caminho}", "x-compat: redirect 302 sem corpo para /admin/termos/... (PortasDoAtendimentoTest)");
		m.put("GET " + A + "/conversas/{conversa_id}/mensagens/{mensagem_id}/imagem", "devolve a imagem (binário) quando existe; só o 404 tem golden");
		// As rotas do painel do cliente que só existem fora da instalação (spec P, D3, foraDaInstalacao): a sessão do dono deste teste é a do cliente da instalação e recebe 404 nelas.
		String foraDaInstalacao = "só do cliente que não é o da instalação (404 para a sessão do dono deste cenário, que é a da instalação): coberta por ";
		m.put("GET /api/cliente/atendimento/{numero_id}", foraDaInstalacao + "AtendimentoDoClienteControllerTest");
		m.put("PUT /api/cliente/atendimento/{numero_id}", foraDaInstalacao + "AtendimentoDoClienteControllerTest");
		m.put("POST /api/cliente/atendimento/{numero_id}/copiar-de/{origem_id}", foraDaInstalacao + "NumerosDoClienteSeletorTest (spec O, O7)");
		m.put("POST /api/cliente/primeiros-passos", foraDaInstalacao + "PrimeirosPassosTest");
		m.put("GET /api/cliente/uso", foraDaInstalacao + "UsoDoClienteTest");
		m.put("DELETE /api/cliente/numeros/{id}", foraDaInstalacao + "DesistenciaDoNumeroTest (spec P1)");
		m.put("PUT /api/conta/nome",
				"troca o nome do usuário logado e a sessão do dono deste cenário não tem usuário de cliente; coberta por NomeDaContaTest (spec P1)");
		m.put("GET /api/cliente/identidade", foraDaInstalacao + "IdentidadeDoClienteTest");
		m.put("PUT /api/cliente/identidade", foraDaInstalacao + "IdentidadeDoClienteTest");
		m.put("GET /api/cliente/identidade/logo", foraDaInstalacao + "IdentidadeDoClienteTest (devolve a imagem)");
		m.put("GET /api/cliente/usuarios", foraDaInstalacao + "EquipeDaClinicaTest");
		m.put("POST /api/cliente/usuarios", foraDaInstalacao + "EquipeDaClinicaTest");
		m.put("PUT /api/cliente/usuarios/{id}", foraDaInstalacao + "EquipeDaClinicaTest");
		m.put("POST /api/cliente/usuarios/{id}/senha", foraDaInstalacao + "EquipeDaClinicaTest");
		m.put("POST /api/cliente/usuarios/{id}/convite", foraDaInstalacao + "ConviteDaEquipeTest (reenvia o e-mail com um token novo a cada chamada)");
		m.put("DELETE /api/cliente/usuarios/{id}/convite", foraDaInstalacao + "ConviteDaEquipeTest");
		m.put("POST /api/conta/convite/aceitar",
				"rota nova da spec E, sem comportamento do Python para comparar, com token de uso único e senha aleatórios, e só com a chave do painel do cliente ligada: coberta por ConviteDaEquipeTest");
		m.put("GET /api/conta/termos", "só o perfil ATENDIMENTO, texto novo da C1 (spec C): coberto por AceitesTest");
		m.put("GET /api/conta/termos/{documento}/{versao}",
				"devolve markdown, não JSON (spec C, C1); versão anterior só para quem a aceitou (spec Z, N1): coberto por AceitesTest");
		m.put("GET /api/conta", "rota nova da C1 (spec C), o prefixo da conexão do cliente, sem comportamento do Python para comparar: coberta por ContaTest");
		m.put("GET /api/conta/aceites", "rota nova da C1 (spec C), sem comportamento do Python para comparar: coberta por AceitesTest");
		m.put("POST /api/conta/aceites", "rota nova da C1 (spec C), sem comportamento do Python para comparar: coberta por AceitesTest");
		m.put("GET /api/cliente/atendimento/{numero_id}",
				"rota da P2: só existe para cliente que não é o da instalação (404 para a operação, que é onde o golden roda): coberta por AtendimentoDoClienteControllerTest");
		m.put("PUT /api/cliente/atendimento/{numero_id}",
				"rota da P2: só existe para cliente que não é o da instalação: coberta por AtendimentoDoClienteControllerTest");
		m.put("POST /api/cliente/primeiros-passos", "rota da P2: só existe para cliente que não é o da instalação: coberta por PrimeirosPassosTest");
		m.put("GET /api/equipe/suporte/clientes", "rota nova do suporte (spec S, S1), só da equipe: coberta por FotografiaDosClientesTest");
		m.put("GET /api/equipe/suporte/clientes/{id}", "rota nova do suporte (spec S, S1), só da equipe: coberta por FichaDoClienteTest");
		m.put("GET /api/equipe/suporte/bases-em-bloco-unico", "rota nova da U14, só da equipe: coberta por BasesEmBlocoUnicoTest");
		m.put("POST /api/equipe/suporte/clientes/{id}/atendimentos", "rota nova do suporte (spec S, S2), só da equipe: coberta por AtendimentoDeSuporteTest");
		for (String rota : new String[]{"GET /api/equipe/acesso-atual", "DELETE /api/equipe/acesso-atual", "POST /api/equipe/acesso-atual/editar"}) {
			m.put(rota, "rota nova do suporte (spec S, S3), só da equipe em acesso ao cliente, com prazo e id gerados: coberta por AcessoAtualTest");
		}
		m.put("POST /api/equipe/clientes",
				"rota nova da C1 (spec C), só da equipe e com senha temporária aleatória: coberta por CriacaoDeClientePelaEquipeTest");
		m.put("POST /api/equipe/clientes/{id}/aceites", "rota nova da C1 (spec C), só da equipe: coberta por AceitesTest");
		m.put("PUT /api/equipe/clientes/{id}/ativacao/etapas/{etapa}", "rota nova da vistoria X (Lote 2), só da equipe: coberta por AtivacaoDoClienteTest");
		m.put("PUT /api/equipe/clientes/{id}/conta-de-teste",
				"rota nova da vistoria X (Lote 6), só da equipe: coberta por ContaDeTesteNaEquipeTest e ContaDeTesteNaCobrancaTest");
		// spec R, R1: rotas novas do painel do cliente, sem comportamento do Python para comparar, e só existem com a chave dos relatórios ligada
		for (String rota : new String[]{"GET /api/cliente/relatorios", "POST /api/cliente/relatorios", "GET /api/cliente/relatorios/previa",
				"GET /api/cliente/relatorios/{id}", "GET /api/cliente/relatorios/config", "PUT /api/cliente/relatorios/config"}) {
			m.put(rota,
					"rota nova da R1 (spec R), só com a chave assistente.relatorios.ativo ligada (a config, também a conta-em-reais.ativo, R3): coberta por RelatoriosControllerTest e ContaEmReaisTest");
		}
		for (String rota : new String[]{"GET /api/conta/config", "POST /api/conta/cadastro", "POST /api/conta/verificar", "POST /api/conta/verificar/reenviar",
				"POST /api/conta/senha/esqueci", "POST /api/conta/senha/redefinir", "GET /api/conta/situacao"}) {
			m.put(rota,
					"rota nova da C2 (spec C), sem comportamento do Python para comparar, com token e e-mail aleatórios: coberta por CadastroPorEmailTest, RedefinicaoDeSenhaTest e ClientePendenteTest");
		}
		for (String rota : new String[]{"GET /api/conta/google/inicio", "GET /api/conta/google/retorno", "POST /api/conta/google/trocar"}) {
			m.put(rota,
					"rota nova da C4 (spec C), sem comportamento do Python para comparar, com state, nonce, PKCE e código de uso único aleatórios, e só com a chave assistente.conta.google.ativo ligada: coberta por GoogleFluxoTest e GoogleContaTest");
		}
		for (String rota : new String[]{"GET /api/conta/ativacao", "PUT /api/conta/ativacao", "POST /api/conta/ativacao/enviar", "GET /api/equipe/cadastros",
				"GET /api/equipe/cadastros/aprovados", "GET /api/equipe/cadastros/{id}", "POST /api/equipe/cadastros/{id}/aprovar",
				"POST /api/equipe/cadastros/{id}/recusar"}) {
			m.put(rota,
					"rota nova da C3 (spec C), sem comportamento do Python para comparar, com datas e ids gerados (a aprovação leva o plano e cria a assinatura em teste, spec B): coberta por FormularioDeAtivacaoTest, FilaDeAprovacaoTest e AprovacaoComPlanoTest");
		}
		for (String rota : new String[]{"GET /api/equipe/planos", "POST /api/equipe/planos", "PATCH /api/equipe/planos/{codigo}",
				"POST /api/equipe/planos/{codigo}/precos", "GET /api/equipe/planos/{codigo}/assinaturas", "GET /api/equipe/clientes/{id}/cobranca",
				"POST /api/equipe/clientes/{id}/assinatura", "POST /api/equipe/clientes/{id}/assinatura/condicoes",
				"POST /api/equipe/clientes/{id}/assinatura/condicoes/{cid}/encerrar", "POST /api/equipe/clientes/{id}/pagamentos/manual",
				"POST /api/equipe/clientes/{id}/assinatura/suspender", "POST /api/equipe/clientes/{id}/assinatura/reativar",
				"POST /api/equipe/clientes/{id}/assinatura/cancelar", "GET /api/equipe/cobranca/previa", "POST /api/equipe/clientes/{id}/assinatura/asaas",
				"POST /api/equipe/clientes/{id}/assinatura/asaas/sincronizar", "POST /api/equipe/clientes/{id}/assinatura/asaas/cartao",
				"PATCH /api/equipe/clientes/{id}/assinatura"}) {
			m.put(rota,
					"rota nova da cobrança (spec A e spec AS, Asaas), só da equipe, sem comportamento do Python para comparar, com ids, datas e valores gerados: coberta por CobrancaPelaEquipeTest, PrecosDosPlanosTest, CobrancaNoPessoalTest, CartaoNoTesteTest e AnualParceladoTest");
		}
		for (String rota : new String[]{"GET /api/equipe/tema", "PUT /api/equipe/tema"}) {
			m.put(rota,
					"rota nova da T2 (paleta do painel da equipe), só da equipe, sem comportamento do Python para comparar: coberta por TemaDaEquipeTest e TemaDaEquipeNoPessoalTest");
		}
		m.put("GET /api/equipe/atualizacoes",
				"rota nova da spec H (Atualizações), só da equipe, sem comportamento do Python para comparar, com o conteúdo do novidades.md: coberta por AtualizacoesDaEquipeTest e NovidadesDoSistemaTest");
		for (String rota : new String[]{"GET /api/conta/dados-cadastrais", "PUT /api/conta/dados-cadastrais", "GET /api/conta/cep/{cep}",
				"GET /api/equipe/clientes/{id}/dados-cadastrais", "PUT /api/equipe/clientes/{id}/dados-cadastrais",
				"POST /api/equipe/clientes/{id}/dados-cadastrais/asaas",
				"GET /api/equipe/cep/{cep}"}) {
			m.put(rota,
					"rota nova dos dados cadastrais (spec D, D1), sem comportamento do Python para comparar, com datas e versões geradas: coberta por DadosCadastraisDoClienteTest e DadosCadastraisDaEquipeTest");
		}
		for (String rota : new String[]{
				"GET /api/equipe/ia/regras-fixas",
				"PUT /api/equipe/ia/regras-fixas/rascunho",
				"DELETE /api/equipe/ia/regras-fixas/rascunho",
				"POST /api/equipe/ia/regras-fixas/previa",
				"POST /api/equipe/ia/regras-fixas/publicar",
				"GET /api/equipe/ia/regras-fixas/versoes",
				"GET /api/equipe/ia/regras-fixas/versoes/{versao}",
				"POST /api/equipe/ia/regras-fixas/versoes/{versao}/voltar",
				"GET /api/equipe/ia/segmentos",
				"GET /api/equipe/ia/segmentos/{segmento}",
				"PUT /api/equipe/ia/segmentos/{segmento}/rascunho",
				"DELETE /api/equipe/ia/segmentos/{segmento}/rascunho",
				"POST /api/equipe/ia/segmentos/{segmento}/previa",
				"POST /api/equipe/ia/segmentos/{segmento}/publicar",
				"GET /api/equipe/ia/segmentos/{segmento}/versoes",
				"GET /api/equipe/ia/segmentos/{segmento}/versoes/{versao}",
				"POST /api/equipe/ia/segmentos/{segmento}/versoes/{versao}/voltar",
				"GET /api/equipe/ia/ajustes-padrao",
				"PUT /api/equipe/ia/ajustes-padrao"}) {
			m.put(rota,
					"rota nova da I2 (Configurações › IA), só da equipe, sem comportamento do Python para comparar, com versões e datas geradas: coberta por ConfiguracoesDaIaTest");
		}
		for (String rota : new String[]{
				"GET /api/equipe/ia/regras-da-agenda",
				"PUT /api/equipe/ia/regras-da-agenda/rascunho",
				"DELETE /api/equipe/ia/regras-da-agenda/rascunho",
				"POST /api/equipe/ia/regras-da-agenda/previa",
				"POST /api/equipe/ia/regras-da-agenda/publicar",
				"GET /api/equipe/ia/regras-da-agenda/versoes",
				"GET /api/equipe/ia/regras-da-agenda/versoes/{versao}",
				"POST /api/equipe/ia/regras-da-agenda/versoes/{versao}/voltar"}) {
			m.put(rota,
					"rota nova da AG4 (aba Regras da agenda), só da equipe, no molde das regras fixas, com versões e datas geradas: coberta por RegrasDaAgendaDaEquipeTest");
		}
		for (String rota : new String[]{"GET /api/cliente/agenda/situacao", "GET /api/cliente/agenda/uso-da-ia", "GET /api/cliente/indicadores/agenda"}) {
			m.put(rota,
					"rota nova da AG8 (ficha da equipe e indicadores da agenda), sem comportamento do Python para comparar, com datas e valores do cenario: coberta por SituacaoDoGrupoEDosAvisosTest, UsoDaIaNaAgendaTest e IndicadoresDaAgendaNoPainelTest");
		}
		for (String rota : new String[]{"GET /api/equipe/membros", "PUT /api/equipe/membros/{id}/publicar-ia"}) {
			m.put(rota,
					"rota nova da I2 (CAI2.5: quem da equipe pode publicar a IA), só do dono, sem comportamento do Python para comparar, com ids e datas gerados: coberta por QuemPublicaAIaTest");
		}
		for (String rota : new String[]{"GET /api/equipe/membros/todos", "POST /api/equipe/membros", "PUT /api/equipe/membros/{id}/ativo",
				"POST /api/equipe/membros/{id}/senha"}) {
			m.put(rota,
					"rota nova da U5 (U24, tela Pessoas), só do dono, sem comportamento do Python para comparar, com ids e senha provisória gerados: coberta por PessoasDaEquipeTest");
		}
		m.put("GET /api/conta/cobranca", "rota nova da cobrança (spec A, Asaas), sem comportamento do Python para comparar: coberta por CobrancaDoClienteTest");
		m.put("POST /api/conta/cobranca/cartao",
				"rota nova da spec AS (cartão no teste pelo checkout do Asaas), só do responsável e com o Asaas ligado, sem comportamento do Python para comparar, com link e validade gerados: coberta por CartaoNoTesteTest");
		m.put("POST /api/asaas/webhook",
				"rota nova da cobrança (spec A, Asaas): recebe o evento do Asaas com o token dele e responde 200 sempre: coberta por ReceptorDoAsaasTest");
		m.put("GET /api/equipe/suporte/clientes", "rota nova do suporte (spec S, S1), só da equipe: coberta por FotografiaDosClientesTest");
		m.put("GET /api/equipe/suporte/clientes/{id}", "rota nova do suporte (spec S, S1), só da equipe: coberta por FichaDoClienteTest");
		m.put("GET /api/equipe/suporte/bases-em-bloco-unico", "rota nova da U14, só da equipe: coberta por BasesEmBlocoUnicoTest");
		m.put("POST /api/equipe/suporte/clientes/{id}/atendimentos", "rota nova do suporte (spec S, S2), só da equipe: coberta por AtendimentoDeSuporteTest");
		for (String rota : new String[]{"GET /api/equipe/acesso-atual", "DELETE /api/equipe/acesso-atual", "POST /api/equipe/acesso-atual/editar"}) {
			m.put(rota, "rota nova do suporte (spec S, S3), só da equipe em acesso ao cliente, com prazo e id gerados: coberta por AcessoAtualTest");
		}
		for (String rota : new String[]{"GET /api/equipe/leads", "POST /api/equipe/leads", "PATCH /api/equipe/leads/{id}",
				"POST /api/equipe/leads/{id}/abrir-conversa",
				"DELETE /api/equipe/leads/{id}"}) {
			m.put(rota,
					"rota nova da LD (tela Leads do site), só da equipe, sem comportamento do Python para comparar, com ids, datas e links gerados: coberta por LeadsDaEquipeTest");
		}
		m.put("POST /api/site/lead",
				"rota nova da LD (formulário da página de venda), pública e sem comportamento do Python para comparar, com ids e datas gerados: coberta por LeadsDoSiteTest");
		m.put("GET /api/equipe/esperando",
				"rota nova da O4, só da equipe, lê cada cliente da camada da equipe e não tem comportamento do Python para comparar: coberta por EsperandoEntreClientesTest");
		return m;
	}
}
