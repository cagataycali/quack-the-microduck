# Privacy policy of Quack: MicroDuck Control

In effect from 22 December 2026. This policy is about the app Quack for iPhone, iPad and Apple Watch, made by Cagatay Cali ("we").

**In short:** we have no server for this app. There are no accounts, no ads, no tracking and no analytics, and the app sends us nothing about you. It talks to your own dashboard. If you use chat, voice or the Thinker, your dashboard can pass what you say and what a camera sees to an AI service that the dashboard's owner chose. This page says what goes where, how long it stays and how you stop it.

## Your dashboard

Quack is a remote control for a Quack dashboard: a program that you, or someone you know, runs on a computer. You choose the dashboard when you pair the app with it. The app sends it:

- your commands to the ducks, such as driving, moves and settings
- your chat messages
- the sound of the microphone, during a voice call on this phone or a live session
- pictures from this phone's camera, about four each second, during a live session with a simulated duck
- the name of this phone, so the owner can tell paired phones apart, and the name you give a friend you invite
- keys and passwords that you type in to set something up, such as an AI service's key or the robot's Wi-Fi password. The app does not keep them.

On your own network this link can be without encryption; the app says so in Settings under Dashboard. Over the internet it is always encrypted, and it may pass a service that the owner uses to make the dashboard reachable, such as Cloudflare.

The dashboard's owner decides how it is set up, who may use it and what it keeps. We cannot see it. If it belongs to somebody else, ask them how they use it.

## AI services

A dashboard that uses only its built-in commands sends nothing to an AI service. Its owner can also connect it to one or more. Quack never contacts an AI service directly: the dashboard does, with its owner's account.

**The app asks you first.** Before something you do on this phone first goes to an AI service, the app names the service, lists what is sent and asks you: Allow or Not now. It asks separately for messages, voice calls, live sessions and the Thinker, and asks again when another service would get something. Until you allow it, nothing is sent, also not through Siri, a widget or the watch. You can see and change your answers at any time in the app, in Settings under Privacy. When the model runs on a computer in the owner's own network, nothing goes to another company, so the app does not ask.

This is what goes out when you allow it:

- **Chat:** your message, the latest part of the conversation, the dashboard's notes and the state of your ducks go to the chat service. If the owner lets agents look through the camera, pictures from the duck's camera go too. The service is OpenAI, Anthropic, Google (Gemini), Amazon Web Services (Bedrock) or another one that the owner entered. It can also be a model on the owner's own computer.
- **Voice calls:** the sound of the microphone goes to the voice service, on this phone or on the duck, together with the latest part of the conversation and the notes. The service is OpenAI, Google (Gemini) or Amazon Web Services (Nova Sonic). When the voice agent looks through the duck's camera, that picture goes to the chat service. If that is also the voice service, and the owner lets agents look through the camera, a call begins with a picture from the duck's camera.
- **Live sessions:** pictures and sound go to OpenAI: from this phone's camera with a simulated duck, from the duck's own camera with a real one, and from the microphone of the phone or the duck. The latest part of the conversation and the notes go with them.
- **The Thinker:** while it is on, it works by itself, also when the app is closed. It sends pictures from the duck's camera, the notes and the latest part of the conversation to the chat service. If the owner also turned on the duck's microphone for it, the duck's pictures and sound go to OpenAI.
- **Agents that film:** when an agent records a short film with a real duck's camera, the film goes to OpenAI if the owner saved a key for OpenAI and lets agents look through the camera.

These services use what they get to make the answer. Their terms for this kind of use say:

- **OpenAI** does not train its models with it unless the account's owner agreed to that, and by default keeps it for up to 30 days to detect abuse. [OpenAI on your data](https://developers.openai.com/api/docs/guides/your-data)
- **Anthropic** does not train its models with it by default, and deletes it within 30 days, except where its rules were broken or the law asks for more. [Anthropic on your data](https://privacy.claude.com/en/articles/7996866-how-long-do-you-store-my-organization-s-data)
- **Google** does not use it to improve its products when the dashboard's key is on a paid plan, and keeps it for a limited time to detect abuse. With a free key, Google does use it to improve its products, and people may read it. [Gemini API terms](https://ai.google.dev/gemini-api/terms)
- **Amazon Web Services** does not give it to the makers of the models. It may keep it for a time to detect abuse, depending on the model. [Amazon Bedrock on your data](https://docs.aws.amazon.com/bedrock/latest/userguide/data-retention.html)

We expect every service that gets your data to protect it at least as well as this policy does. A free Google key does not, so do not use chat, voice or the Thinker with one if you mind. For any other service that the dashboard's owner entered, ask the owner.

## What the dashboard keeps

- **Conversations** stay on the dashboard as text, also what was said in a voice call. The sound of a call or live session is not kept. There is no automatic end: they stay until the owner deletes the dashboard's data.
- **Notes** that you or the agents save stay until somebody deletes them. You can do that in the app, under Agents, Memory.
- **Runs:** while a duck does something, the dashboard can record it: measurements, the duck's camera and microphone, and what was asked. The owner can turn this off. A run stays until somebody deletes it. You can do that in the app, under Runs.
- **Maps, names of places and recordings of measurements** stay until somebody deletes or replaces them.
- **Other events**, such as commands and warnings, are kept up to about the latest 5,000.
- **This phone:** the dashboard keeps its name, when it was last used, and a fingerprint of its key, until the owner removes it.

## What stays on your phone and watch

- The key you get when you pair, in Apple's keychain. The watch has its own copy.
- The last known state of your ducks, their names, moves and places, the latest camera picture of a duck that you asked Siri for or put in a widget, and drawings of the ducks, so that widgets, Siri and the watch have something to show.
- Your answers about AI services. The watch gets them too.
- Your settings and favourites, and a store of films from the gallery, up to 200 MB.

Forgetting the dashboard in the app deletes the key and everything about your ducks, on the watch too as soon as it hears from the phone. Deleting the app deletes the rest.

## Camera, microphone and speech

The app uses the camera to scan a code and in a live session. It uses the microphone to dictate, in a voice call and in a live session. It uses them only while you do that, and iOS asks you first. You can change your answer at any time in the Settings of iOS, under Quack.

When you dictate, your phone turns speech into text by itself where it can. Where it cannot, Apple does that under [Apple's privacy policy](https://www.apple.com/legal/privacy/).

When you ask Siri for something, Apple handles what you say, and Quack gets the request.

Quack can save a picture to your photo library when you ask it to. It cannot look through your library.

## Other places data can go

- **Hugging Face:** films and pictures in the gallery of moves load from Hugging Face. It sees your internet address then, as with any website. Nothing else about you is sent. [Hugging Face's privacy policy](https://huggingface.co/privacy)
- **Runs you share:** a run leaves the dashboard only when somebody exports it, or sends it to a Hugging Face account that they name. Deleting a run afterwards does not delete that copy.
- **Telegram:** if the owner connected a Telegram bot, messages with it, also the Thinker's messages and pictures, pass through Telegram. [Telegram's privacy policy](https://telegram.org/privacy)
- **The robot and its maker:** a real duck can send anonymous usage data to Pollen Robotics. You can turn this on or off in the app, under Care. There you can also sign the robot in to Hugging Face, publish a card with its numbers, or send its live video to a receiver that you name. Those three happen only when somebody chooses them.
- **Apple:** if you let Apple share analytics with app developers, Apple may give us crash reports and usage numbers. They do not contain your messages, pictures or sound.
- **TestFlight:** if you test the app with TestFlight, Apple gives us crash reports, how often you opened the app and on which kind of device, and the feedback and screenshots you choose to send. If you joined through the public link, we do not see your name or e-mail address unless you add it to your feedback. We use this only to make the app better. [TestFlight and privacy](https://www.apple.com/legal/privacy/data/en/test-flight/)

We do not sell data, and we do not use it for ads.

## The demo flock

The demo flock runs on your phone. What you write to it and do with it goes to no dashboard and to no AI service. The AI model it shows is part of the simulation; nothing is sent to it.

## How to stop, and how to delete

- **Stop sharing with AI services:** in the app, open Settings, Privacy and turn off what you do not want any more. That ends a running voice call or live session, and the app sends nothing more of that kind. A Thinker that is on goes on until you turn it off under Agents. This counts for your phone and watch; other people who use the dashboard decide for themselves. The dashboard's owner can choose the built-in commands as the model. Then chat and the Thinker send nothing to an AI service any more.
- **End this phone's access:** forget the dashboard in the app, in Settings under Dashboard. The owner can also remove this phone on the dashboard, in Settings under Phones. That ends its key at once.
- **Delete what a dashboard keeps:** delete notes and runs in the app. For conversations and everything else, ask the dashboard's owner.
- **Delete what an AI service keeps:** it is stored under the account of the dashboard's owner, so ask the owner. The services delete it by themselves after the time in their terms.
- **Ask us:** we have no data about you to delete, unless you wrote to us or tested the app with TestFlight. Then we use your address and message only to answer you, and delete them when you ask.

## Children

Quack is not aimed at children under 13, and we collect no data from anyone, of any age. If a child plays with the ducks, an adult should pair the app and answer the questions about AI services, because they can send words, sound and pictures to an AI service. Those services have their own age limits.

## Changes

If this policy changes, the new text and its date will be on this page. If we ever wanted to collect data ourselves, we would say so here and ask you in the app first.

## Contact

Questions about privacy: [cagatay.developer@gmail.com](mailto:cagatay.developer@gmail.com). Questions about the app that everybody may read: [GitHub issues](https://github.com/cagataycali/quack-the-microduck/issues).
